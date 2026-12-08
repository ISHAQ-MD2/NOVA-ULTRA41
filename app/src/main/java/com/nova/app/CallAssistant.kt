package com.nova.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * AI Call Assistant Engine:
 * - Outgoing SIM & WhatsApp calls with speakerphone TTS prompt ("Sajid ko call karke poocho...").
 * - Incoming SIM call auto-answer / screening via PhoneStateReceiver + TelecomManager (ANSWER_PHONE_CALLS).
 * - Incoming WhatsApp / WhatsApp Business call auto-answer via NovaNotificationListenerService + Accessibility fallback.
 * - Custom per-caller or global ("jo bhi call aaye...") rules stored persistently.
 *
 * Note on Android OS audio rules: Android 10+ restricts direct injection into VOICE_UPLINK, so NOVA plays
 * spoken prompts through the loudspeaker (speakerphone ON) where the call microphone picks it up clearly.
 */
object CallAssistant {

    data class CallRule(
        val id: String,
        val target: String,        // "*" for all callers, or contact name / number
        val targetDigits: String,  // last 10 digits if numeric/resolved
        val channel: String,       // "any", "sim", "whatsapp"
        val mode: String,          // "ask_and_hangup", "speak_and_hangup", "decline_and_message"
        val speakText: String,
        val hangupAfter: Boolean,
        val onceOnly: Boolean,
        val createdAt: Long = System.currentTimeMillis()
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("target", target)
            .put("targetDigits", targetDigits)
            .put("channel", channel)
            .put("mode", mode)
            .put("speakText", speakText)
            .put("hangupAfter", hangupAfter)
            .put("onceOnly", onceOnly)
            .put("createdAt", createdAt)

        companion object {
            fun fromJson(o: JSONObject): CallRule = CallRule(
                id = o.optString("id", System.currentTimeMillis().toString()),
                target = o.optString("target", "*"),
                targetDigits = o.optString("targetDigits", ""),
                channel = o.optString("channel", "any"),
                mode = o.optString("mode", "ask_and_hangup"),
                speakText = o.optString("speakText", ""),
                hangupAfter = o.optBoolean("hangupAfter", true),
                onceOnly = o.optBoolean("onceOnly", false),
                createdAt = o.optLong("createdAt", System.currentTimeMillis())
            )
        }
    }

    private const val PREF_RULES = "call_rules"
    private const val PREF_AUTO_ALL = "feat_call_auto_all"
    private const val WA_PKG = "com.whatsapp"
    private const val WA_BIZ_PKG = "com.whatsapp.w4b"

    @Volatile var inCallSession = false
    @Volatile var waCallOngoing = false
    @Volatile var waCallConnected = false
    @Volatile var waCallNotifKey = ""
    @Volatile private var waCallNotifAt = 0L
    @Volatile private var busyHandlingCall = false
    @Volatile private var lastHandledKey = ""
    @Volatile private var lastHandledAt = 0L
    @Volatile var activeWaHangupIntent: PendingIntent? = null

    fun isAutoAnswerAll(ctx: Context): Boolean =
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getBoolean(PREF_AUTO_ALL, false)

    fun setAutoAnswerAll(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().putBoolean(PREF_AUTO_ALL, on).apply()
    }

    fun markWaCallNotification(key: String, connected: Boolean) {
        waCallNotifKey = key
        waCallNotifAt = System.currentTimeMillis()
        waCallOngoing = true
        waCallConnected = connected
    }

    fun isAnyCallActive(ctx: Context): Boolean {
        if (inCallSession || busyHandlingCall) return true
        if (isSimCallActive(ctx)) return true
        val acc = NovaAccessibilityService.instance
        val waUiActive = acc?.isWhatsAppCallActive() == true
        val waUiConnected = acc?.isWhatsAppCallConnected() == true
        val audioInCall = isCallAudioModeActive(ctx)
        if (waCallOngoing && !waUiActive && !audioInCall && System.currentTimeMillis() - waCallNotifAt > 4000L) {
            // Notification removal missed or notification was stale -> auto-clear so owner mic never gets stuck!
            waCallOngoing = false
            waCallConnected = false
            activeWaHangupIntent = null
            waCallNotifKey = ""
        }
        return waUiConnected || waUiActive || waCallConnected || (waCallOngoing && audioInCall)
    }

    fun isNotificationListenerEnabled(ctx: Context): Boolean {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
        return flat.contains(ComponentName(ctx, NovaNotificationListenerService::class.java).flattenToString())
    }

    @Synchronized
    fun rules(ctx: Context): List<CallRule> {
        val raw = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getString(PREF_RULES, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { CallRule.fromJson(arr.getJSONObject(it)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    private fun saveRules(ctx: Context, list: List<CallRule>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().putString(PREF_RULES, arr.toString()).apply()
    }

    @Synchronized
    fun addOrUpdateRule(
        ctx: Context,
        target: String,
        targetDigits: String,
        channel: String,
        mode: String,
        speakText: String,
        hangupAfter: Boolean,
        onceOnly: Boolean
    ): CallRule {
        val cleanTarget = target.trim().ifEmpty { "*" }
        val cleanCh = when (channel.lowercase().trim()) {
            "sim", "local", "phone", "cellular" -> "sim"
            "whatsapp", "wa", "whatsapp_business", "business" -> "whatsapp"
            else -> "any"
        }
        val cleanMode = when (mode.lowercase().trim()) {
            "speak_and_hangup", "speak", "reply", "tell" -> "speak_and_hangup"
            "decline_and_message", "decline", "reject" -> "decline_and_message"
            else -> "ask_and_hangup"
        }
        val dTail = targetDigits.filter { it.isDigit() }.takeLast(10)
        val defaultSpeech = if (cleanMode == "ask_and_hangup") {
            "Assalam o Alaikum, ${Personas.userName(ctx)} abhi masroof hain, main unki assistant NOVA bol rahi hoon. Batayein kya kaam hai?"
        } else {
            speakText
        }
        val finalSpeech = speakText.trim().ifEmpty { defaultSpeech }
        val cur = rules(ctx).filterNot {
            it.target.equals(cleanTarget, ignoreCase = true) && (it.channel == cleanCh || cleanCh == "any")
        }.toMutableList()
        val rule = CallRule(
            id = "cr_${System.currentTimeMillis() % 100000}",
            target = cleanTarget,
            targetDigits = dTail,
            channel = cleanCh,
            mode = cleanMode,
            speakText = finalSpeech,
            hangupAfter = hangupAfter,
            onceOnly = onceOnly
        )
        cur.add(0, rule)
        saveRules(ctx, cur)
        return rule
    }

    @Synchronized
    fun removeRule(ctx: Context, idOrAll: String): String {
        val q = idOrAll.trim()
        if (q.equals("all", ignoreCase = true) || q.isEmpty()) {
            saveRules(ctx, emptyList())
            return "Saari call auto-answer rules hata di gayi hain."
        }
        val cur = rules(ctx)
        val next = cur.filterNot {
            it.id.equals(q, ignoreCase = true) || it.target.equals(q, ignoreCase = true)
        }
        return if (next.size == cur.size) {
            "Rule '$q' nahi mili."
        } else {
            saveRules(ctx, next)
            "Rule '$q' hata di gayi."
        }
    }

    fun matchIncomingRule(ctx: Context, callerName: String, callerNumber: String, channel: String): CallRule? {
        val list = rules(ctx)
        val nameL = callerName.trim().lowercase()
        val digitsTail = callerNumber.filter { it.isDigit() }.takeLast(10)

        // Specific caller/number rules take priority over global "*" rule
        val specific = list.firstOrNull { r ->
            if (r.target == "*") return@firstOrNull false
            if (r.channel != "any" && r.channel != channel) return@firstOrNull false
            val tL = r.target.lowercase()
            val nameMatch = nameL.isNotEmpty() && (nameL == tL || nameL.contains(tL) || tL.contains(nameL))
            val numMatch = digitsTail.length >= 7 && r.targetDigits.length >= 7 &&
                (digitsTail.endsWith(r.targetDigits) || r.targetDigits.endsWith(digitsTail))
            nameMatch || numMatch
        }
        if (specific != null) return specific

        val wildcard = list.firstOrNull { r ->
            r.target == "*" && (r.channel == "any" || r.channel == channel)
        }
        if (wildcard != null) return wildcard

        if (isAutoAnswerAll(ctx)) {
            return CallRule(
                id = "auto_all_default",
                target = "*",
                targetDigits = "",
                channel = "any",
                mode = "ask_and_hangup",
                speakText = "Assalam o Alaikum, ${Personas.userName(ctx)} abhi masroof hain, main NOVA bol rahi hoon. Ji batayein kya kaam hai?",
                hangupAfter = true,
                onceOnly = false
            )
        }
        return null
    }

    /** Accessibility UI fallback when full-screen WhatsApp or ColorOS dialer incoming call appears. */
    fun onIncomingCallUiDetected(ctx: Context, callerName: String, channel: String) {
        val prefs = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("feat_call_assistant", true)) return
        val rule = matchIncomingRule(ctx, callerName, "", channel) ?: return
        handleIncomingCall(ctx, rule, callerName, "", channel, null, null)
    }

    fun lookupContactName(ctx: Context, phoneNumber: String): String {
        if (phoneNumber.isBlank()) return ""
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return ""
        var c: Cursor? = null
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber))
            c = ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
            if (c != null && c.moveToFirst()) c.getString(0) ?: "" else ""
        } catch (_: Exception) {
            ""
        } finally {
            try { c?.close() } catch (_: Exception) {}
        }
    }

    // ---------- Speakerphone & Audio Helpers ----------
    fun setSpeakerphone(ctx: Context, on: Boolean) {
        val am = try { ctx.getSystemService(AudioManager::class.java) } catch (_: Throwable) { null } ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                if (on) {
                    val spk = am.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (spk != null) am.setCommunicationDevice(spk)
                } else {
                    am.clearCommunicationDevice()
                }
            }
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = on
        } catch (_: Throwable) {}
    }

    fun ensureCallSpeakerOn(ctx: Context) {
        setSpeakerphone(ctx, true)
        try {
            NovaAccessibilityService.instance?.ensureUiSpeakerOn()
        } catch (_: Throwable) {}
    }

    fun speakOverSpeaker(ctx: Context, text: String, prebuiltFile: File? = null) {
        if (text.isBlank()) return
        ensureCallSpeakerOn(ctx)
        val am = try { ctx.getSystemService(AudioManager::class.java) } catch (_: Throwable) { null }
        val prevMusicVol = try { am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1 } catch (_: Throwable) { -1 }
        val maxMusicVol = try { am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: -1 } catch (_: Throwable) { -1 }
        val prevVoiceVol = try { am?.getStreamVolume(AudioManager.STREAM_VOICE_CALL) ?: -1 } catch (_: Throwable) { -1 }
        val maxVoiceVol = try { am?.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL) ?: -1 } catch (_: Throwable) { -1 }
        if (am != null && maxMusicVol > 0) {
            try { am.setStreamVolume(AudioManager.STREAM_MUSIC, (maxMusicVol * 0.95f).toInt().coerceAtLeast(1), 0) } catch (_: Throwable) {}
        }
        if (am != null && maxVoiceVol > 0) {
            try { am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, (maxVoiceVol * 0.95f).toInt().coerceAtLeast(1), 0) } catch (_: Throwable) {}
        }

        try {
            val audioFile = prebuiltFile?.takeIf { it.exists() && it.length() > 200 }
                ?: TtsFile.synth(ctx, text, 9_000L, preferWavForSpeaker = true)
            if (audioFile != null && audioFile.exists()) {
                val playedOk = playFileOverSpeaker(audioFile, AudioAttributes.USAGE_MEDIA) ||
                    playFileOverSpeaker(audioFile, AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                try { audioFile.delete() } catch (_: Throwable) {}
                if (playedOk) return
            }

            // Fallback to direct Android TextToSpeech
            val latch = CountDownLatch(1)
            var tts: TextToSpeech? = null
            tts = TextToSpeech(ctx.applicationContext) { st ->
                val e = tts
                if (st == TextToSpeech.SUCCESS && e != null) {
                    VoiceEngine.configureTts(ctx, e)
                    e.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) { latch.countDown() }
                        @Deprecated("old api") override fun onError(id: String?) { latch.countDown() }
                        override fun onError(id: String?, code: Int) { latch.countDown() }
                    })
                    e.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), "nova_call_say")
                } else {
                    latch.countDown()
                }
            }
            try { latch.await(15, TimeUnit.SECONDS) } catch (_: Exception) {}
            try { tts?.shutdown() } catch (_: Exception) {}
        } finally {
            if (am != null && prevMusicVol >= 0) {
                try { am.setStreamVolume(AudioManager.STREAM_MUSIC, prevMusicVol, 0) } catch (_: Throwable) {}
            }
            if (am != null && prevVoiceVol >= 0) {
                try { am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, prevVoiceVol, 0) } catch (_: Throwable) {}
            }
        }
    }

    private fun playFileOverSpeaker(audioFile: File, usage: Int): Boolean {
        val latch = CountDownLatch(1)
        val mp = MediaPlayer()
        var started = false
        var failed = false
        val startAt = System.currentTimeMillis()
        return try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(audioFile.absolutePath)
            mp.setVolume(1.0f, 1.0f)
            mp.setOnCompletionListener { latch.countDown() }
            mp.setOnErrorListener { _, _, _ -> failed = true; latch.countDown(); true }
            mp.prepare()
            mp.start()
            started = true
            latch.await(22, TimeUnit.SECONDS)
            started && !failed && (System.currentTimeMillis() - startAt >= 180L)
        } catch (_: Throwable) {
            false
        } finally {
            try { mp.release() } catch (_: Throwable) {}
        }
    }

    /** Captures caller's speech over speakerphone. During live calls uses concurrent AudioRecord+Gemini first (fast & Urdu-accurate), falling back to SpeechRecognizer. */
    fun listenCallerReply(ctx: Context, listenMs: Long = 7500L): String {
        val totalMs = listenMs.coerceIn(2200L, 14000L)
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Thread.sleep(totalMs)
            return ""
        }
        val startedAt = System.currentTimeMillis()
        if (Net.online(ctx) && Keys.active(ctx).isNotEmpty()) {
            val (txt, osZeroBlocked) = captureCallerAudioDetailed(ctx, totalMs.coerceAtMost(8500L))
            if (txt.isNotBlank()) return txt
            if (!osZeroBlocked) {
                val rem = totalMs - (System.currentTimeMillis() - startedAt)
                if (rem < 2400L) return ""
            }
        }

        val remForSr = (totalMs - (System.currentTimeMillis() - startedAt)).coerceAtLeast(3200L)
        val main = Handler(Looper.getMainLooper())
        val latch = CountDownLatch(1)
        var captured = ""
        var sr: SpeechRecognizer? = null

        main.post {
            try {
                if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
                    latch.countDown()
                    return@post
                }
                val rec = SpeechRecognizer.createSpeechRecognizer(ctx.applicationContext)
                sr = rec
                rec.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(p: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(v: Float) {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(t: Int, p: Bundle?) {}
                    override fun onError(err: Int) { latch.countDown() }
                    override fun onPartialResults(b: Bundle?) {
                        val list = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val t = list?.firstOrNull()?.trim().orEmpty()
                        if (t.isNotEmpty()) captured = t
                    }
                    override fun onResults(b: Bundle?) {
                        val list = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val t = list?.firstOrNull()?.trim().orEmpty()
                        if (t.isNotEmpty()) captured = t
                        latch.countDown()
                    }
                })
                val ri = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ur-PK")
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                }
                rec.startListening(ri)
            } catch (_: Throwable) {
                latch.countDown()
            }
        }

        latch.await(remForSr.coerceAtMost(7500L), TimeUnit.MILLISECONDS)
        main.post {
            try { sr?.stopListening() } catch (_: Throwable) {}
            try { sr?.destroy() } catch (_: Throwable) {}
        }
        return captured
    }

    /** Captures speakerphone PCM clip (preferring AccessibilityService context for Android 10+ concurrent capture) and transcribes via Gemini. */
    private fun captureCallerAudioDetailed(ctx: Context, maxMs: Long): Pair<String, Boolean> {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(3200)
        val audioCtx = NovaAccessibilityService.instance ?: ctx.applicationContext
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.DEFAULT
        )
        var rec: AudioRecord? = null
        for (src in sources) {
            try {
                val r = AudioRecord(src, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf)
                if (r.state == AudioRecord.STATE_INITIALIZED) {
                    rec = r
                    break
                }
                r.release()
            } catch (_: Throwable) {}
        }
        val activeRec = rec ?: return "" to true

        val out = ByteArrayOutputStream()
        var hadSpeech = false
        var lastVoiceAt = System.currentTimeMillis()
        var nonZeroSeen = false
        return try {
            activeRec.startRecording()
            val buf = ByteArray(1600)
            val deadline = System.currentTimeMillis() + maxMs.coerceIn(2200L, 8500L)
            val silenceCutoff = System.currentTimeMillis() + 2000L
            while (System.currentTimeMillis() < deadline) {
                val n = activeRec.read(buf, 0, buf.size)
                if (n <= 0) break
                out.write(buf, 0, n)
                var sum = 0.0
                var maxAbs = 0
                var i = 0
                while (i + 1 < n) {
                    val v = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)).toShort().toInt()
                    val a = kotlin.math.abs(v)
                    if (a > maxAbs) maxAbs = a
                    sum += v * v
                    i += 2
                }
                if (maxAbs > 4) nonZeroSeen = true
                if (!nonZeroSeen && System.currentTimeMillis() > silenceCutoff) {
                    return "" to true
                }
                val rms = kotlin.math.sqrt(sum / (n / 2).coerceAtLeast(1))
                if (rms > 130.0) {
                    hadSpeech = true
                    lastVoiceAt = System.currentTimeMillis()
                } else if (hadSpeech && System.currentTimeMillis() - lastVoiceAt > 1050L) {
                    break
                }
            }
            try { activeRec.stop() } catch (_: Throwable) {}
            if (!hadSpeech || out.size() < 3200) return "" to false

            val boostedPcm = GeminiVoiceSynth.normalizePcmLoudness(out.toByteArray())
            val tmpWav = File(audioCtx.cacheDir, "call_cap_${System.currentTimeMillis()}.wav")
            val wavFile = GeminiVoiceSynth.writeWav(boostedPcm, tmpWav, sampleRate) ?: return "" to false
            val bytes = wavFile.readBytes()
            try { wavFile.delete() } catch (_: Throwable) {}

            val prompt = "Listen carefully to this phone speakerphone audio clip from a live call. " +
                "Transcribe ONLY the words spoken by the caller (Urdu, Hinglish, Hindi, Punjabi, or English). " +
                "If there is only silence or background noise with no speech, reply with an empty string."
            val parts = JSONArray()
                .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav").put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))))
                .put(JSONObject().put("text", prompt))
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            val res = GeminiRest.post(ctx, body)
            if (!res.ok) return "" to false
            val arr = JSONObject(res.text).optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")
            val rawText = buildString {
                if (arr != null) for (k in 0 until arr.length()) append(arr.optJSONObject(k)?.optString("text", "") ?: "")
            }.trim()
            val cleaned = if (rawText.lowercase() in setOf("silence", "(silence)", "[silence]", "none", "no speech", "empty")) "" else rawText
            cleaned to false
        } catch (_: Throwable) {
            "" to !nonZeroSeen
        } finally {
            try { activeRec.release() } catch (_: Throwable) {}
        }
    }

    /** Builds a clean natural opening line before pickup so TTS can pre-render while phone rings. */
    fun buildOpeningGreeting(ctx: Context, whoLabel: String, goal: String): String {
        val owner = Personas.userName(ctx)
        val cleanGoal = goal.trim()
        return if (cleanGoal.isEmpty()) {
            "Assalam o Alaikum $whoLabel, main $owner ki taraf se NOVA bol rahi hoon."
        } else {
            "Assalam o Alaikum $whoLabel, main $owner ki taraf se NOVA bol rahi hoon. $cleanGoal"
        }
    }

    /** Multi-turn continuous live conversation during an ongoing SIM or WhatsApp call over speakerphone. */
    fun runLiveCallConversation(
        ctx: Context,
        whoLabel: String,
        isWa: Boolean,
        topicOrGoal: String,
        maxTurns: Int = 8,
        hangupAfter: Boolean = true,
        preplannedGreeting: String = "",
        prebuiltGreetingFile: File? = null
    ): String {
        val app = ctx.applicationContext
        val history = ArrayList<String>()
        val transcript = StringBuilder()
        inCallSession = true
        ensureCallSpeakerOn(app)
        try {
            val owner = Personas.userName(app)
            val limit = maxTurns.coerceIn(2, 14)

            // Speak pre-synthesized opening line immediately (~0.6s after pickup) so caller hears NOVA right away!
            val opening = preplannedGreeting.trim().ifEmpty { buildOpeningGreeting(app, whoLabel, topicOrGoal) }
            Thread.sleep(650L)
            ensureCallSpeakerOn(app)
            speakOverSpeaker(app, opening, prebuiltGreetingFile)
            history.add("NOVA: $opening")
            transcript.append("NOVA: $opening\n")

            for (turn in 0 until limit) {
                if (!isAnyCallActive(app) && !(isWa && NovaAccessibilityService.instance?.isWhatsAppCallActive() == true)) {
                    break
                }
                val callerReply = listenCallerReply(app, 6800L).trim()
                if (callerReply.isNotEmpty()) {
                    history.add("$whoLabel: $callerReply")
                    transcript.append("$whoLabel: $callerReply\n")
                    val low = callerReply.lowercase()
                    if (low.contains("allah hafiz") || low.contains("khuda hafiz") || low.contains("bye")) {
                        speakOverSpeaker(app, "Allah Hafiz.")
                        if (hangupAfter) endAnyCall(app)
                        break
                    }
                } else if (turn >= 1) {
                    speakOverSpeaker(app, "Theek hai, main $owner ko bata dungi. Allah Hafiz.")
                    if (hangupAfter) endAnyCall(app)
                    break
                }

                if (turn == limit - 1) {
                    if (hangupAfter) {
                        speakOverSpeaker(app, "Theek hai, shukriya. Allah Hafiz.")
                        Thread.sleep(300L)
                        endAnyCall(app)
                    }
                    break
                }

                val reply = nextCallTurnReply(app, owner, whoLabel, topicOrGoal, history)
                val shouldEnd = reply.contains("[END_CALL]", ignoreCase = true)
                val spoken = reply.replace(Regex("\\[END_CALL]", RegexOption.IGNORE_CASE), "").trim()
                if (spoken.isNotEmpty()) {
                    ensureCallSpeakerOn(app)
                    speakOverSpeaker(app, spoken)
                    history.add("NOVA: $spoken")
                    transcript.append("NOVA: $spoken\n")
                }
                if (shouldEnd) {
                    if (hangupAfter) {
                        Thread.sleep(300L)
                        endAnyCall(app)
                    }
                    break
                }
            }
            val summary = transcript.toString().trim()
            Memory.log("call", "Live conversation with $whoLabel:\n$summary")
            notifyOwnerCallOutcome(app, "📞 Live call ($whoLabel) complete:\n${summary.take(500)}")
            return if (summary.isNotEmpty()) "OK: $whoLabel se call par baat ho gayi:\n$summary"
            else "OK: $whoLabel ko call karke baat complete kar li."
        } finally {
            inCallSession = false
            waCallOngoing = false
            waCallConnected = false
            if (hangupAfter) {
                setSpeakerphone(app, false)
            }
        }
    }

    private fun nextCallTurnReply(
        ctx: Context,
        ownerName: String,
        callerName: String,
        goal: String,
        history: List<String>
    ): String {
        val sys = "You are NOVA, $ownerName's personal AI assistant currently speaking LIVE on a phone call with $callerName over speakerphone. " +
            "Your task/goal from $ownerName: \"$goal\".\n" +
            "Rules:\n" +
            "1) Speak naturally in warm Urdu/Hinglish (1-2 short conversational sentences max).\n" +
            "2) NEVER talk about technical limitations, Android permissions, mic access, or speakerphone. You ARE talking live right now.\n" +
            "3) Stay focused ONLY on the caller ($callerName) and the conversation goal.\n" +
            "4) If caller didn't answer clearly or was silent on the first prompt, politely repeat the core question once in a shorter way.\n" +
            "5) When the goal is complete or the caller says goodbye, write a polite closing like 'Theek hai, Allah Hafiz.' followed by [END_CALL]."
        val histText = if (history.isEmpty()) "(Call just connected; start politely with Assalam o Alaikum and the topic.)" else history.joinToString("\n")
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", histText)))))
        val res = GeminiRest.post(ctx, body)
        if (!res.ok) {
            return if (history.isEmpty()) "Assalam o Alaikum $callerName, main $ownerName ki taraf se NOVA bol rahi hoon. $goal" else "Ji theek hai, main $ownerName ko bata dungi. Allah Hafiz. [END_CALL]"
        }
        return try {
            val arr = JSONObject(res.text).optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")
            buildString {
                if (arr != null) for (i in 0 until arr.length()) append(arr.optJSONObject(i)?.optString("text", "") ?: "")
            }.trim().ifEmpty { "Assalam o Alaikum, $goal" }
        } catch (_: Throwable) {
            "Assalam o Alaikum, $goal"
        }
    }

    private fun isCallAudioModeActive(ctx: Context): Boolean {
        return try {
            val mode = ctx.getSystemService(AudioManager::class.java)?.mode
            mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
        } catch (_: Throwable) {
            false
        }
    }

    /** Keeps LiveClient paused until an active ongoing call finishes, then resumes cleanly. */
    fun waitUntilCallEndsAndResume(ctx: Context, lc: LiveClient?, summaryNote: String) {
        if (lc == null) return
        Thread {
            val app = ctx.applicationContext
            val maxWait = System.currentTimeMillis() + 5 * 60_000L
            Thread.sleep(2500L)
            while (System.currentTimeMillis() < maxWait && (isAnyCallActive(app) || isCallAudioModeActive(app))) {
                Thread.sleep(1000L)
            }
            waCallOngoing = false
            waCallConnected = false
            activeWaHangupIntent = null
            setSpeakerphone(app, false)
            Thread.sleep(350L)
            lc.resumeAfterVoice(summaryNote)
        }.also { it.isDaemon = true; it.start() }
    }

    // ---------- Telecom / Call Control ----------
    @SuppressLint("MissingPermission")
    fun isSimCallActive(ctx: Context): Boolean {
        return try {
            if (ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                ctx.getSystemService(TelecomManager::class.java)?.isInCall == true
            } else {
                val am = ctx.getSystemService(AudioManager::class.java)
                am?.mode == AudioManager.MODE_IN_CALL
            }
        } catch (_: Throwable) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun answerSimCall(ctx: Context): Boolean {
        if (ctx.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return false
        return try {
            @Suppress("DEPRECATION")
            ctx.getSystemService(TelecomManager::class.java)?.acceptRingingCall()
            true
        } catch (_: Throwable) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun endAnyCall(ctx: Context): Boolean {
        var ended = false
        if (Build.VERSION.SDK_INT >= 28 && ctx.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
            try {
                @Suppress("DEPRECATION")
                ended = ctx.getSystemService(TelecomManager::class.java)?.endCall() == true
            } catch (_: Throwable) {}
        }
        if (!ended) {
            activeWaHangupIntent?.let { pi ->
                try {
                    pi.send()
                    activeWaHangupIntent = null
                    ended = true
                } catch (_: Throwable) {}
            }
        }
        if (!ended) {
            val acc = NovaAccessibilityService.instance
            if (acc != null) {
                ended = acc.clickExact(listOf("End call", "Hang up", "Decline", "End"))
            }
        }
        if (ended) {
            waCallOngoing = false
            waCallConnected = false
            activeWaHangupIntent = null
        }
        return ended
    }

    /** Wait up to `timeoutMs` for an outgoing SIM or WhatsApp call to connect (timer `00:` on screen or Telecom active). */
    fun waitForConnect(ctx: Context, isWhatsApp: Boolean, timeoutMs: Long = 26_000L): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        val acc = NovaAccessibilityService.instance
        val timerRegex = Regex("\\b\\d{1,2}:\\d{2}\\b")
        var sawRinging = false
        Thread.sleep(1200L)
        while (System.currentTimeMillis() < end) {
            if (isWhatsApp) {
                if (waCallConnected || acc?.isWhatsAppCallConnected() == true) return true
                val txt = acc?.dumpText(1200) ?: ""
                val isRingingText = txt.contains("Calling", true) || txt.contains("Ringing", true) || txt.contains("Connecting", true)
                if (isRingingText) sawRinging = true
                if (!isRingingText && timerRegex.containsMatchIn(txt) && acc?.isWhatsAppCallActive() == true) return true
                if (sawRinging && txt.isNotEmpty() && !isRingingText && acc?.isWhatsAppCallActive() == false) {
                    return false
                }
            } else {
                val am = ctx.getSystemService(AudioManager::class.java)
                val txt = acc?.dumpText(1200) ?: ""
                val isDialing = txt.contains("Dialing", true) || txt.contains("Ringing", true) || txt.contains("Calling", true)
                if (!isDialing && timerRegex.containsMatchIn(txt) && isSimCallActive(ctx)) {
                    return true
                }
                if (am?.mode == AudioManager.MODE_IN_CALL && !isDialing && System.currentTimeMillis() > end - timeoutMs + 3500L) {
                    if (txt.isEmpty() || timerRegex.containsMatchIn(txt)) return true
                }
            }
            Thread.sleep(450L)
        }
        return !isWhatsApp && isSimCallActive(ctx)
    }

    // ---------- Incoming Call Execution Flow ----------
    fun handleIncomingCall(
        ctx: Context,
        rule: CallRule,
        callerName: String,
        callerNumber: String,
        channel: String,
        answerIntent: PendingIntent? = null,
        declineIntent: PendingIntent? = null
    ) {
        val app = ctx.applicationContext
        val key = "$channel|${callerName.ifBlank { callerNumber }}"
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (busyHandlingCall) return
            if (key == lastHandledKey && now - lastHandledAt < 15_000L) return
            busyHandlingCall = true
            lastHandledKey = key
            lastHandledAt = now
        }
        if (declineIntent != null) activeWaHangupIntent = declineIntent

        Thread {
            Keys.withAgent(11) {
            val lc = LiveService.liveClient
            val whoDisplay = callerName.ifBlank { callerNumber }.ifBlank { "Caller" }
            try {
                if (rule.onceOnly) removeRule(app, rule.id)

                if (rule.mode == "decline_and_message") {
                    if (declineIntent != null) {
                        try { declineIntent.send() } catch (_: Throwable) {}
                    } else {
                        endAnyCall(app)
                    }
                    Thread.sleep(1000L)
                    if (rule.speakText.isNotBlank() && (callerNumber.isNotBlank() || callerName.isNotBlank())) {
                        val target = callerNumber.ifBlank { callerName }
                        Tools.execute(app, "whatsapp_send", JSONObject().put("who", target).put("message", rule.speakText))
                    }
                    notifyOwnerCallOutcome(app, "📞 Call from $whoDisplay declined & replied: ${rule.speakText}")
                    return@withAgent
                }

                // Pause LiveClient mic cleanly only when incoming call is being answered!
                lc?.suspendForVoice(forCall = true, callLabel = whoDisplay)
                Thread.sleep(500L)

                var answered = false
                if (channel == "sim") {
                    answered = answerSimCall(app)
                    if (!answered) {
                        answered = NovaAccessibilityService.instance?.answerCallUiFallback(false) == true
                    }
                } else {
                    if (answerIntent != null) {
                        try {
                            answerIntent.send()
                            answered = true
                        } catch (_: Throwable) {}
                    }
                    if (!answered) {
                        answered = NovaAccessibilityService.instance?.answerCallUiFallback(true) == true
                    }
                }

                if (!answered) {
                    notifyOwnerCallOutcome(app, "⚠️ Incoming call from $whoDisplay could not be auto-answered (grant Phone / Notification / Accessibility access).")
                    return@withAgent
                }

                // Pre-synthesize the opening message while answering so caller hears NOVA right after speakerphone activates
                val preExec = java.util.concurrent.Executors.newSingleThreadExecutor()
                val preFuture = preExec.submit(java.util.concurrent.Callable {
                    Keys.withAgent(11) { TtsFile.synth(app, rule.speakText, 9_000L, preferWavForSpeaker = true) }
                })

                // Wait for call UI to open, then tap UI Speaker ON reliably before speaking!
                val uiWaitDeadline = System.currentTimeMillis() + 3400L
                while (System.currentTimeMillis() < uiWaitDeadline) {
                    val acc = NovaAccessibilityService.instance
                    if ((channel != "sim" && acc?.isWhatsAppCallActive() == true) ||
                        (channel == "sim" && isSimCallActive(app))) {
                        break
                    }
                    Thread.sleep(300L)
                }
                for (k in 0 until 3) {
                    ensureCallSpeakerOn(app)
                    Thread.sleep(350L)
                }

                val preOpeningFile = try { preFuture.get(2, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Throwable) { null }
                preExec.shutdownNow()

                var callerSaid = ""
                val transcript = StringBuilder()
                if (rule.mode == "ask_and_hangup") {
                    val history = ArrayList<String>()
                    val owner = Personas.userName(app)
                    ensureCallSpeakerOn(app)
                    speakOverSpeaker(app, rule.speakText, preOpeningFile)
                    history.add("NOVA: ${rule.speakText}")
                    transcript.append("NOVA: ${rule.speakText}\n")

                    var silentCount = 0
                    for (turn in 0 until 4) {
                        val reply = listenCallerReply(app, 7800L).trim()
                        if (reply.isNotEmpty()) {
                            silentCount = 0
                            callerSaid = if (callerSaid.isBlank()) reply else "$callerSaid | $reply"
                            history.add("$whoDisplay: $reply")
                            transcript.append("$whoDisplay: $reply\n")
                            val low = reply.lowercase()
                            if (low.contains("allah hafiz") || low.contains("khuda hafiz") || low.contains("bye")) {
                                ensureCallSpeakerOn(app)
                                speakOverSpeaker(app, "Theek hai, main $owner ko bata dungi. Allah Hafiz.")
                                break
                            }
                            val next = nextCallTurnReply(
                                app, owner, whoDisplay,
                                "Answer $whoDisplay's incoming call for $owner, politely acknowledge what they said, ask if they want to add anything else, and close politely once their message is clear.",
                                history
                            )
                            val shouldEnd = next.contains("[END_CALL]", ignoreCase = true)
                            val spoken = next.replace(Regex("\\[END_CALL]", RegexOption.IGNORE_CASE), "").trim()
                            if (spoken.isNotEmpty()) {
                                ensureCallSpeakerOn(app)
                                speakOverSpeaker(app, spoken)
                                history.add("NOVA: $spoken")
                                transcript.append("NOVA: $spoken\n")
                            }
                            if (shouldEnd || turn == 3) break
                        } else {
                            silentCount++
                            if (silentCount == 1 && turn == 0) {
                                ensureCallSpeakerOn(app)
                                speakOverSpeaker(app, "Ji hello, main NOVA bol rahi hoon — aapki awaaz thori halki aa rahi hai, please batayein $owner se kya kaam hai?")
                            } else {
                                ensureCallSpeakerOn(app)
                                speakOverSpeaker(app, "Theek hai, main $owner ko aapki call ka bata dungi. Allah Hafiz.")
                                break
                            }
                        }
                    }
                    Thread.sleep(300L)
                } else {
                    ensureCallSpeakerOn(app)
                    speakOverSpeaker(app, rule.speakText, preOpeningFile)
                    Thread.sleep(450L)
                }

                if (rule.hangupAfter) {
                    endAnyCall(app)
                    Thread.sleep(500L)
                }

                val summary = if (callerSaid.isNotBlank()) {
                    "📞 $channel call ($whoDisplay) — unhon ne kaha: \"$callerSaid\""
                } else if (rule.mode == "ask_and_hangup") {
                    "📞 $channel call ($whoDisplay) answered & asked; caller ki awaaz saaf record nahi hui, call end kar di."
                } else {
                    "📞 $channel call ($whoDisplay) ko NOVA ne keh diya: \"${rule.speakText}\""
                }
                notifyOwnerCallOutcome(app, summary)
            } catch (e: Throwable) {
                Memory.log("call-err", e.message ?: "error")
            } finally {
                setSpeakerphone(app, false)
                activeWaHangupIntent = null
                waCallOngoing = false
                waCallConnected = false
                busyHandlingCall = false
                Thread.sleep(350L)
                lc?.resumeAfterVoice("")
            }
            }
        }.also { it.isDaemon = true; it.start() }
    }

    private fun notifyOwnerCallOutcome(ctx: Context, summary: String) {
        Memory.log("call", summary)
        WallBus.pushFeed("CALL", summary)
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel("nova_calls", "NOVA Call Assistant", NotificationManager.IMPORTANCE_HIGH)
            )
            val pi = PendingIntent.getActivity(
                ctx, 962,
                Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(ctx, "nova_calls")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("NOVA Call Report")
                .setContentText(summary)
                .setStyle(Notification.BigTextStyle().bigText(summary))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(962, n)
        } catch (_: Throwable) {}
    }
}

/** Incoming & Ongoing SIM Call Broadcast Receiver -> routes matching calls & pauses owner mic during calls. */
class PhoneStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val prefs = context.getSharedPreferences("nova", Context.MODE_PRIVATE)
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return

        if (state == TelephonyManager.EXTRA_STATE_OFFHOOK) {
            if (!CallAssistant.inCallSession) {
                LiveService.liveClient?.pauseForExternalCall("SIM")
            }
            return
        }
        if (state == TelephonyManager.EXTRA_STATE_IDLE) {
            CallAssistant.waCallOngoing = false
            CallAssistant.waCallConnected = false
            LiveService.liveClient?.resumeAfterExternalCall()
            return
        }

        if (!prefs.getBoolean("feat_call_assistant", true)) return
        if (state != TelephonyManager.EXTRA_STATE_RINGING) return

        @Suppress("DEPRECATION")
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)?.trim().orEmpty()
        val name = CallAssistant.lookupContactName(context, number)
        val rule = CallAssistant.matchIncomingRule(context, name, number, "sim")
        if (rule != null) {
            CallAssistant.handleIncomingCall(context, rule, name, number, "sim")
        }
    }
}

/** Notification Listener -> detects incoming & ongoing WhatsApp & WhatsApp Business calls even when screen is off. */
class NovaNotificationListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b") return

        val n = sbn.notification ?: return
        val ex = n.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val isMissed = text.contains("missed", ignoreCase = true) || title.contains("missed", ignoreCase = true)
        if (isMissed) return

        val isOngoingFlag = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val isCall = n.category == Notification.CATEGORY_CALL ||
            (isOngoingFlag && (text.contains("voice call", ignoreCase = true) ||
                text.contains("video call", ignoreCase = true) ||
                text.contains("Ongoing", ignoreCase = true) ||
                text.contains("Calling", ignoreCase = true) ||
                text.contains("Ringing", ignoreCase = true)))
        if (!isCall) return

        var answerIntent: PendingIntent? = null
        var declineIntent: PendingIntent? = null
        n.actions?.forEach { act ->
            val lbl = act.title?.toString()?.lowercase() ?: ""
            if (lbl.contains("answer") || lbl.contains("accept")) answerIntent = act.actionIntent
            if (lbl.contains("decline") || lbl.contains("reject") || lbl.contains("hang") || lbl.contains("end")) {
                declineIntent = act.actionIntent
            }
        }
        if (declineIntent != null) CallAssistant.activeWaHangupIntent = declineIntent

        if (answerIntent == null && isOngoingFlag) {
            val isConnectedNotif = text.contains("Ongoing", ignoreCase = true) ||
                Regex("\\b\\d{1,2}:\\d{2}\\b").containsMatchIn(text) ||
                (declineIntent != null && !text.contains("Calling", ignoreCase = true) && !text.contains("Ringing", ignoreCase = true))
            CallAssistant.markWaCallNotification(sbn.key ?: "", isConnectedNotif)
            if (isConnectedNotif && !CallAssistant.inCallSession) {
                LiveService.liveClient?.pauseForExternalCall("WhatsApp")
            }
            return
        }
        if (answerIntent == null) return

        val prefs = getSharedPreferences("nova", MODE_PRIVATE)
        if (!prefs.getBoolean("feat_call_assistant", true)) return
        val rule = CallAssistant.matchIncomingRule(this, title, "", "whatsapp") ?: return
        CallAssistant.handleIncomingCall(this, rule, title, "", "whatsapp", answerIntent, declineIntent)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b") {
            val cat = sbn.notification?.category
            if (cat == Notification.CATEGORY_CALL || sbn.key == CallAssistant.waCallNotifKey) {
                CallAssistant.activeWaHangupIntent = null
                CallAssistant.waCallOngoing = false
                CallAssistant.waCallConnected = false
                CallAssistant.waCallNotifKey = ""
                if (!CallAssistant.inCallSession) {
                    LiveService.liveClient?.resumeAfterExternalCall()
                }
            }
        }
    }
}
