package com.nova.app

import android.content.Context
import android.media.*
import android.os.Handler
import android.os.Looper
import android.util.Base64
import okhttp3.*
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Online Human-Voice Synthesizer backed by Gemini Live (24 kHz PCM16 audio).
 * Produces the exact same realistic girl/boy voice that NOVA uses in live conversation
 * (Aoede, Kore, Leda, Zephyr, Fenrir, Puck, Charon, Orus) for:
 *  - Outgoing & Incoming AI Calls (speakerphone WAV)
 *  - WhatsApp AI voice notes (AAC .m4a / .wav)
 *  - Reminders & Voice Tone Preview in PersonaActivity
 */
object GeminiVoiceSynth {
    private const val SAMPLE_RATE = 24000
    private val http = Net.client(pingSec = 0, readTimeoutSec = 90)
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var previewPlayer: MediaPlayer? = null
    @Volatile private var previewGen = 0

    fun stopPreview() {
        previewGen++
        try {
            previewPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (_: Throwable) {}
        previewPlayer = null
        Vol.setSpeaking(false)
    }

    /** Synthesizes `text` into raw 24kHz PCM16 mono bytes using Gemini Live WebSocket. */
    fun synthPcm(
        ctx: Context,
        text: String,
        voiceName: String = Personas.effectiveVoice(ctx),
        timeoutMs: Long = 16_000L
    ): ByteArray? {
        val clean = text.trim()
        if (clean.isEmpty() || !Net.online(ctx)) return null
        val keyPool = Keys.activePool(ctx)
        if (keyPool.isEmpty()) return null

        val prefs = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)
        val custom = prefs.getString("model", "")?.trim().orEmpty()
        val candidateModels = LinkedHashSet<String>().apply {
            if (custom.isNotEmpty() && (custom.contains("live") || custom.contains("native-audio"))) {
                add(custom.removePrefix("models/"))
            }
            add("gemini-2.5-flash-native-audio-preview-12-2025")
            addAll(LiveClient.MODELS)
        }.toList()

        for (model in candidateModels) {
            for (k in keyPool) {
                val pcm = attemptPcm(ctx, k, model, voiceName, clean, timeoutMs)
                if (pcm != null && pcm.size > 1600) return pcm
            }
        }
        return null
    }

    private fun attemptPcm(
        ctx: Context,
        key: String,
        model: String,
        voiceName: String,
        text: String,
        timeoutMs: Long
    ): ByteArray? {
        val latch = CountDownLatch(1)
        val pcmOut = ByteArrayOutputStream()
        var wsRef: WebSocket? = null
        val url = "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$key"

        val sysPrompt =
            "You are a pure human voice narrator. Read the user's exact text aloud ONCE verbatim, " +
                "in a natural, warm, human voice matching its exact language (Urdu, Hinglish, English, Arabic, etc.). " +
                "Do NOT greet, do NOT answer questions, do NOT translate, and do NOT add any extra words before or after the text."

        val setupJson = JSONObject().put("setup", JSONObject().apply {
            put("model", "models/$model")
            put("generationConfig", JSONObject().apply {
                put("responseModalities", JSONArray().put("AUDIO"))
                put("speechConfig", JSONObject().put("voiceConfig",
                    JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName))))
            })
            put("systemInstruction", JSONObject().put("parts",
                JSONArray().put(JSONObject().put("text", sysPrompt))))
        }).toString()

        val turnJson = JSONObject().put("clientContent", JSONObject().apply {
            put("turns", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", text)))
            }))
            put("turnComplete", true)
        }).toString()

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(setupJson)
            }

            override fun onMessage(webSocket: WebSocket, msg: String) {
                handleMsg(webSocket, msg)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleMsg(webSocket, bytes.utf8())
            }

            private fun handleMsg(webSocket: WebSocket, msg: String) {
                try {
                    val j = JSONObject(msg)
                    if (j.has("setupComplete")) {
                        webSocket.send(turnJson)
                        return
                    }
                    val sc = j.optJSONObject("serverContent") ?: return
                    val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val b64 = parts.getJSONObject(i).optJSONObject("inlineData")?.optString("data")
                            if (!b64.isNullOrEmpty()) {
                                val raw = Base64.decode(b64, Base64.DEFAULT)
                                synchronized(pcmOut) { pcmOut.write(raw) }
                            }
                        }
                    }
                    if (sc.optBoolean("turnComplete")) {
                        latch.countDown()
                    }
                } catch (_: Throwable) {}
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Net.markSlowEvent()
                latch.countDown()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                latch.countDown()
            }
        }

        wsRef = http.newWebSocket(Request.Builder().url(url).build(), listener)
        try {
            latch.await(timeoutMs.coerceIn(5000L, 90_000L), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {}
        try { wsRef?.close(1000, "done") } catch (_: Throwable) {}
        val bytes = synchronized(pcmOut) { pcmOut.toByteArray() }
        return if (bytes.size > 1600) bytes else null
    }

    /** Writes 24kHz PCM16 mono data to a standard RIFF WAV file for crisp MediaPlayer playback. */
    fun synthWav(
        ctx: Context,
        text: String,
        outFile: File,
        voiceName: String = Personas.effectiveVoice(ctx),
        timeoutMs: Long = 16_000L,
        boostForSpeaker: Boolean = false
    ): File? {
        val rawPcm = synthPcm(ctx, text, voiceName, timeoutMs) ?: return null
        val pcm = if (boostForSpeaker) normalizePcmLoudness(rawPcm) else rawPcm
        return writeWav(pcm, outFile, SAMPLE_RATE)
    }

    /** Peak-normalizes 16-bit PCM mono up to ~92% headroom so speakerphone playback reaches call mics clearly. */
    fun normalizePcmLoudness(pcm: ByteArray): ByteArray {
        var peak = 1
        var i = 0
        while (i + 1 < pcm.size) {
            val s = kotlin.math.abs(((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt())
            if (s > peak) peak = s
            i += 2
        }
        val target = 30000.0
        val gain = (target / peak.toDouble()).coerceIn(1.0, 2.8)
        if (gain <= 1.05) return pcm
        val out = ByteArray(pcm.size)
        var j = 0
        while (j + 1 < pcm.size) {
            val v = (((pcm[j + 1].toInt() shl 8) or (pcm[j].toInt() and 0xFF)).toShort().toInt() * gain)
                .toInt().coerceIn(-32767, 32767)
            out[j] = (v and 0xFF).toByte()
            out[j + 1] = ((v ushr 8) and 0xFF).toByte()
            j += 2
        }
        return out
    }

    /** Synthesizes to AAC .m4a (preferred by WhatsApp audio attachment sharing), falling back to .wav. */
    fun synthM4a(
        ctx: Context,
        text: String,
        outBaseNoExt: File,
        voiceName: String = Personas.effectiveVoice(ctx),
        timeoutMs: Long = 18_000L
    ): File? {
        val pcm = synthPcm(ctx, text, voiceName, timeoutMs) ?: return null
        val m4aFile = File(outBaseNoExt.parentFile, outBaseNoExt.name + ".m4a")
        if (encodePcmToM4a(pcm, m4aFile)) return m4aFile
        val wavFile = File(outBaseNoExt.parentFile, outBaseNoExt.name + ".wav")
        return writeWav(pcm, wavFile)
    }

    fun writeWav(pcm: ByteArray, outFile: File, sampleRate: Int = SAMPLE_RATE): File? {
        return try {
            outFile.parentFile?.mkdirs()
            val totalDataLen = pcm.size + 36
            val byteRate = sampleRate * 2
            val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(totalDataLen)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16) // PCM chunk size
                putShort(1.toShort()) // AudioFormat = PCM
                putShort(1.toShort()) // Channels = 1 (Mono)
                putInt(sampleRate)
                putInt(byteRate)
                putShort(2.toShort()) // BlockAlign
                putShort(16.toShort()) // BitsPerSample
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(pcm.size)
            }.array()
            FileOutputStream(outFile).use { fos ->
                fos.write(hdr)
                fos.write(pcm)
            }
            if (outFile.exists() && outFile.length() > 100) outFile else null
        } catch (_: Throwable) {
            null
        }
    }

    /** Hardware/Android MediaCodec AAC-LC -> MediaMuxer .m4a encoder (API 26+). */
    private fun encodePcmToM4a(pcm: ByteArray, outFile: File): Boolean {
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            outFile.parentFile?.mkdirs()
            if (outFile.exists()) outFile.delete()

            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            val info = MediaCodec.BufferInfo()
            var offset = 0
            var inputDone = false
            var outputDone = false
            var ptsUs = 0L

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            if (offset >= pcm.size) {
                                codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val chunk = minOf(inBuf.remaining(), pcm.size - offset)
                                inBuf.put(pcm, offset, chunk)
                                offset += chunk
                                val samples = chunk / 2
                                codec.queueInputBuffer(inIdx, 0, chunk, ptsUs, 0)
                                ptsUs += (samples * 1_000_000L) / SAMPLE_RATE
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            if (!muxerStarted) {
                                trackIndex = muxer.addTrack(codec.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, outBuf, info)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            outFile.exists() && outFile.length() > 500
        } catch (_: Throwable) {
            false
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { if (muxerStarted) muxer?.stop() } catch (_: Throwable) {}
            try { muxer?.release() } catch (_: Throwable) {}
        }
    }

    /** Blocking online playback using the selected Gemini human voice. */
    fun playTextBlocking(
        ctx: Context,
        text: String,
        voiceName: String = Personas.effectiveVoice(ctx),
        timeoutMs: Long = 22_000L
    ): Boolean {
        val tmp = File(ctx.cacheDir, "gv_${System.currentTimeMillis()}.wav")
        val wav = synthWav(ctx, text, tmp, voiceName, timeoutMs.coerceAtMost(18_000L)) ?: return false
        val latch = CountDownLatch(1)
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(wav.absolutePath)
            mp.setOnCompletionListener { latch.countDown() }
            mp.setOnErrorListener { _, _, _ -> latch.countDown(); true }
            mp.prepare()
            Vol.setSpeaking(true)
            mp.start()
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            true
        } catch (_: Throwable) {
            false
        } finally {
            Vol.setSpeaking(false)
            try { mp.release() } catch (_: Throwable) {}
            try { wav.delete() } catch (_: Throwable) {}
        }
    }

    /** Plays an instant preview sample for PersonaActivity's online voice test button. */
    fun playPreviewAsync(
        ctx: Context,
        voiceName: String,
        sampleText: String,
        onState: (String) -> Unit
    ) {
        stopPreview()
        val myGen = previewGen
        main.post { onState("Loading $voiceName voice...") }
        Thread {
            if (!Net.online(ctx)) {
                main.post { onState("Internet OFF hai — online voice preview ke liye net ON karo") }
                return@Thread
            }
            if (Keys.active(ctx).isEmpty()) {
                main.post { onState("Gemini API key Setup mein add karo") }
                return@Thread
            }
            val tmp = File(ctx.cacheDir, "preview_${voiceName}_${System.currentTimeMillis()}.wav")
            val wav = synthWav(ctx, sampleText, tmp, voiceName, 14_000L)
            if (myGen != previewGen) {
                try { wav?.delete() } catch (_: Throwable) {}
                return@Thread
            }
            if (wav == null) {
                main.post { onState("Preview fail — net ya API key check karo") }
                return@Thread
            }
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                mp.setDataSource(wav.absolutePath)
                mp.setOnCompletionListener {
                    Vol.setSpeaking(false)
                    try { it.release() } catch (_: Throwable) {}
                    try { wav.delete() } catch (_: Throwable) {}
                    if (previewPlayer === it) previewPlayer = null
                    main.post { if (myGen == previewGen) onState("Ready: $voiceName") }
                }
                mp.setOnErrorListener { _, _, _ ->
                    Vol.setSpeaking(false)
                    try { wav.delete() } catch (_: Throwable) {}
                    main.post { if (myGen == previewGen) onState("Playback error") }
                    true
                }
                mp.prepare()
                if (myGen != previewGen) {
                    mp.release()
                    wav.delete()
                    return@Thread
                }
                previewPlayer = mp
                Vol.setSpeaking(true)
                mp.start()
                main.post { onState("Playing $voiceName...") }
            } catch (_: Throwable) {
                Vol.setSpeaking(false)
                try { mp.release() } catch (_: Throwable) {}
                try { wav.delete() } catch (_: Throwable) {}
                main.post { if (myGen == previewGen) onState("Audio playback fail") }
            }
        }.also { it.isDaemon = true; it.start() }
    }
}
