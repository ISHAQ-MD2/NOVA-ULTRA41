package com.nova.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class NovaAccessibilityService : AccessibilityService() {
    companion object { @Volatile var instance: NovaAccessibilityService? = null }

    private var presentRx: android.content.BroadcastReceiver? = null
    override fun onServiceConnected() {
        instance = this
        try {
            presentRx = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context, i: Intent) {
                    // phone unlock hua: ruke hue kaam ko 2.5 second baad shuru karo
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ try { PendingTasks.runNext(applicationContext) } catch (_: Exception) {} }, 2500)
                }
            }
            registerReceiver(presentRx, android.content.IntentFilter(Intent.ACTION_USER_PRESENT))
        } catch (_: Exception) {}
    }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; try { presentRx?.let { unregisterReceiver(it) } } catch (_: Exception) {}; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    private var lastAdCheck = 0L
    private var lastCallUiCheck = 0L
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null) return
        val t = e.eventType
        if (t != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && t != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.termux") return

        val now = System.currentTimeMillis()
        // Incoming call UI fallback when notifications are suppressed or dialer uses full-screen UI
        if (now - lastCallUiCheck >= 1000L && getSharedPreferences("nova", MODE_PRIVATE).getBoolean("feat_call_assistant", true)) {
            val isCallPkg = pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b" ||
                pkg.contains("incallui", true) || pkg.contains("dialer", true) || pkg == "com.android.server.telecom"
            if (isCallPkg) {
                lastCallUiCheck = now
                try {
                    val (isIncoming, isWa) = looksLikeIncomingCallUi(pkg)
                    if (isIncoming) {
                        val caller = extractIncomingCallerName()
                        CallAssistant.onIncomingCallUiDetected(applicationContext, caller, if (isWa) "whatsapp" else "sim")
                    }
                } catch (_: Exception) {}
            }
        }

        if (pkg.startsWith("com.android.systemui")) return
        if (now - lastAdCheck < 1200) return
        lastAdCheck = now
        if (!getSharedPreferences("nova", MODE_PRIVATE).getBoolean("adskip", true)) return
        try { skipAd(pkg) } catch (_: Exception) {}
    }

    /** Ad par "Skip" / "Skip ad" / "Close ad" button mile to dabao. Sirf "Skip" akela sirf YouTube mein (baaki apps mein galti se na dabe). */
    fun skipAd(pkg: String = ""): Boolean {
        val root = rootInActiveWindow ?: return false
        val yt = pkg.startsWith("com.google.android.youtube") || (root.packageName?.toString() ?: "").startsWith("com.google.android.youtube")
        var done = false
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || done) return
            val t = n.text?.toString()?.trim()?.lowercase(); val d = n.contentDescription?.toString()?.trim()?.lowercase()
            val id = n.viewIdResourceName ?: ""
            val hit = id.endsWith("skip_ad_button") || listOf(t, d).any { s ->
                s != null && s.length <= 24 && (s.startsWith("skip ad") || s == "close ad" || s == "ad close" || s == "close ads" || (yt && s == "skip")) }
            if (hit && n.isVisibleToUser) {
                var x: AccessibilityNodeInfo? = n
                while (x != null) { if (x.isClickable && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { done = true; return }; x = x.parent }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return done
    }

    /** (x,y) par ungli dabaye rakho ms millisecond (fire/record button jaisa). */
    fun holdAt(x: Float, y: Float, ms: Long): Boolean {
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, ms.coerceIn(50, 60_000))).build()
        val latch = CountDownLatch(1); val ok = AtomicBoolean(false)
        if (!dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok.set(true); latch.countDown() }
            override fun onCancelled(d: GestureDescription?) { latch.countDown() }
        }, null)) return false
        latch.await(ms + 4000, TimeUnit.MILLISECONDS)
        return ok.get()
    }

    @Volatile private var holdDone: CountDownLatch? = null
    @Volatile private var holdOk = false
    @Volatile private var micX = 0f
    @Volatile private var micY = 0f

    /** Mic button dabao aur pakde rakho (background mein) - swipe nahi. Wait ke liye holdWait(). */
    fun holdStart(labels: List<String>, ms: Long): Boolean {
        val r = findMic(labels) ?: return false
        micX = r.centerX().toFloat(); micY = r.centerY().toFloat()
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(Path().apply { moveTo(micX, micY) }, 0, ms.coerceIn(500, 59_000))).build()
        val l = CountDownLatch(1); holdDone = l; holdOk = false
        return dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { holdOk = true; l.countDown() }
            override fun onCancelled(d: GestureDescription?) { l.countDown() }
        }, null)
    }
    fun holdWait(ms: Long): Boolean { try { holdDone?.await(ms, TimeUnit.MILLISECONDS) } catch (_: Exception) {}; return holdOk }
    /** Naya chhota tap purani pakad ko cancel kar deta hai (jab record shuru hi na hui ho). */
    fun cancelHold() { tap(micX, micY) }

    override fun onInterrupt() {}

    fun back() = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home() = performGlobalAction(GLOBAL_ACTION_HOME)
    fun recents() = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun notifications() = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun lock() = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    fun screenshot() = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)

    private fun gesture(path: Path, dur: Long): Boolean {
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, dur.coerceAtLeast(1))).build()
        val latch = CountDownLatch(1); val ok = AtomicBoolean(false)
        val sent = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok.set(true); latch.countDown() }
            override fun onCancelled(d: GestureDescription?) { latch.countDown() }
        }, null)
        if (!sent) return false
        latch.await(4, TimeUnit.SECONDS)
        return ok.get()
    }

    /** Button ko ms tak dabaye rakho (WhatsApp mic: dabao-bolo-chhodo = voice message bhej do). */
    @Volatile var lastHoldFound = false

    /**
     * Strictly locates WhatsApp's bottom-right compose-bar Voice Record button:
     * - Prefers exact resource-id `voice_note_btn`
     * - Or requires right-corner (`centerX >= 76%` width) AND bottom bar (`top >= 82%` height or vertically aligned with compose EditText)
     * - Never clicks chat message bubbles on the left/middle!
     */
    private fun findMic(labels: List<String>): Rect? {
        val root = rootInActiveWindow ?: return null
        val dm = resources.displayMetrics
        val minTop = (dm.heightPixels * 0.80f).toInt()
        val minRightCenterX = (dm.widthPixels * 0.76f).toInt()
        val r0 = Rect()

        var idMatch: Rect? = null
        var editRect: Rect? = null
        var bestBtn: Rect? = null

        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            if (n.isVisibleToUser) {
                if (n.isEditable && editRect == null) {
                    n.getBoundsInScreen(r0)
                    if (r0.top >= (dm.heightPixels * 0.55f).toInt() && r0.width() > 0) {
                        editRect = Rect(r0)
                    }
                }
                val id = n.viewIdResourceName?.lowercase().orEmpty()
                if (id.endsWith("voice_note_btn") || id.endsWith("record_button")) {
                    n.getBoundsInScreen(r0)
                    if (r0.width() > 0 && r0.height() > 0) idMatch = Rect(r0)
                }
                val t = n.text?.toString()?.trim()
                val d = n.contentDescription?.toString()?.trim()
                if (labels.any { l ->
                        (t != null && t.length < 40 && t.contains(l, true)) ||
                            (d != null && d.length < 40 && d.contains(l, true))
                    }) {
                    n.getBoundsInScreen(r0)
                    if (r0.width() > 0 && r0.height() > 0 && r0.centerX() >= minRightCenterX && r0.top >= minTop) {
                        if (bestBtn == null || r0.centerY() > bestBtn!!.centerY()) {
                            bestBtn = Rect(r0)
                        }
                    }
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)

        if (idMatch != null) return idMatch
        val e = editRect
        if (bestBtn != null) {
            // Confirm bestBtn is at or below the compose row (not an accidental item above Message box)
            if (e == null || bestBtn!!.centerY() >= e.top - (24 * dm.density).toInt()) {
                return bestBtn
            }
        }
        if (e != null) {
            val x = dm.widthPixels - (30 * dm.density).toInt()
            return Rect(x - 6, e.centerY() - 6, x + 6, e.centerY() + 6)
        }
        return null
    }

    /** Clears any accidental selected message / emoji reaction overlay inside WhatsApp chat. */
    fun clearChatSelectionIfActive() {
        val txt = dumpText(1200).lowercase()
        if (txt.contains("react with") || txt.contains("add reaction") || txt.contains("selected")) {
            back()
            Thread.sleep(500)
        }
    }

    fun hasMicButton(labels: List<String>): Boolean = findMic(labels) != null

    /** Mic dabao -> thodi der pakdo -> upar swipe karo: WhatsApp recording lock (haath hata sakte ho). */
    fun lockVoiceRecording(labels: List<String>): Boolean {
        val r = findMic(labels) ?: return false
        val x = r.centerX().toFloat(); val y = r.centerY().toFloat()
        val up = 240 * resources.displayMetrics.density
        val s1 = GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, 850, true)
        val l1 = CountDownLatch(1); val ok1 = AtomicBoolean(false)
        if (!dispatchGesture(GestureDescription.Builder().addStroke(s1).build(), object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok1.set(true); l1.countDown() }
            override fun onCancelled(d: GestureDescription?) { l1.countDown() }
        }, null)) return false
        l1.await(3, TimeUnit.SECONDS)
        if (!ok1.get()) return false
        val s2 = s1.continueStroke(Path().apply { moveTo(x, y); lineTo(x, y - up) }, 0, 450, false)
        val l2 = CountDownLatch(1); val ok2 = AtomicBoolean(false)
        if (!dispatchGesture(GestureDescription.Builder().addStroke(s2).build(), object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok2.set(true); l2.countDown() }
            override fun onCancelled(d: GestureDescription?) { l2.countDown() }
        }, null)) return false
        l2.await(3, TimeUnit.SECONDS)
        if (!ok2.get()) return false
        Thread.sleep(650)
        val txt = dumpText(1200).lowercase()
        return txt.contains("send") || txt.contains("delete") || txt.contains("pause") || Regex("\\b0:\\d{2}\\b").containsMatchIn(txt)
    }

    /** Chat taiyar hai? (message box ya voice button screen par aa gaya) */
    fun voiceReady(): Boolean {
        val root = rootInActiveWindow ?: return false
        fun any(n: AccessibilityNodeInfo?): Boolean {
            if (n == null) return false
            if (n.isEditable) return true
            for (i in 0 until n.childCount) if (any(n.getChild(i))) return true
            return false
        }
        return any(root)
    }

    fun holdByLabel(labels: List<String>, ms: Long): Boolean {
        lastHoldFound = false
        val r = findMic(labels) ?: return false
        if (r.width() <= 0) return false
        lastHoldFound = true
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(
            Path().apply { moveTo(r.centerX().toFloat(), r.centerY().toFloat()) }, 0, ms.coerceIn(500, 59_000))).build()
        val latch = CountDownLatch(1); val ok = AtomicBoolean(false)
        if (!dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok.set(true); latch.countDown() }
            override fun onCancelled(d: GestureDescription?) { latch.countDown() }
        }, null)) return false
        latch.await(ms + 4000, TimeUnit.MILLISECONDS)
        return ok.get()
    }

    fun tap(x: Float, y: Float): Boolean = gesture(Path().apply { moveTo(x, y) }, 60)
    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long): Boolean =
        gesture(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, ms)

    /** v30: WhatsApp jaisi list mein row ke TEXT (title) se dhoondh kar poori row click karo - group ki photo/avatar par nahi, chat khulti hai. */
    fun clickRowByText(q: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val nodes = root.findAccessibilityNodeInfosByText(q)
        val cand = nodes.filter { it.text != null && it.text.toString().contains(q, true) }
        val list = if (cand.isNotEmpty()) cand else nodes.toList()
        for (n in list) {
            var x: AccessibilityNodeInfo? = n
            while (x != null) { if (x.isClickable && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true; x = x.parent }
        }
        for (n in list) { val r = Rect(); n.getBoundsInScreen(r); if (r.width() > 0 && r.height() > 0) return tap(r.centerX().toFloat(), r.centerY().toFloat()) }
        return false
    }

    /** Group/Contact Info screen par khade hain ya chat mein - taake "photo par click, chat nahi khulti" wala bug pakda ja sake. */
    fun looksLikeInfoScreen(): Boolean {
        val t = dumpText(2500).lowercase()
        return listOf("exit group", "group description", "added by", "group settings", "block contact", "report contact", "disappearing messages", "mute notifications").any { t.contains(it) }
    }

    fun clickText(t: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val nodes = root.findAccessibilityNodeInfosByText(t)
        for (n in nodes) {
            var x: AccessibilityNodeInfo? = n
            while (x != null) {
                if (x.isClickable && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                x = x.parent
            }
        }
        for (n in nodes) {            // clickable parent nahi mila: seedha centre par tap
            val r = Rect(); n.getBoundsInScreen(r)
            if (r.width() > 0 && r.height() > 0) return tap(r.centerX().toFloat(), r.centerY().toFloat())
        }
        return false
    }

    private fun findEditable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.isEditable) return n
        for (i in 0 until n.childCount) { val r = findEditable(n.getChild(i)); if (r != null) return r }
        return null
    }

    fun hasActiveWindow(): Boolean = rootInActiveWindow != null

    fun focusAndClickEditable(): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root) ?: return false
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return true
    }

    fun typeText(s: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root) ?: return false
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s)
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    /** Tap a matching button in the top 24% toolbar only (avoids tapping chat bubbles). */
    fun clickInTopBar(labels: List<String>): Boolean {
        val root = rootInActiveWindow ?: return false
        val maxY = (resources.displayMetrics.heightPixels * 0.24f).toInt()
        val r = Rect()
        val exactHits = ArrayList<AccessibilityNodeInfo>()
        val containsHits = ArrayList<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            if (n.isVisibleToUser) {
                n.getBoundsInScreen(r)
                if (r.top in 0..maxY && r.width() > 0 && r.height() > 0) {
                    val t = n.text?.toString()?.trim()
                    val d = n.contentDescription?.toString()?.trim()
                    if (labels.any { it.equals(t, true) || it.equals(d, true) }) {
                        exactHits.add(n)
                    } else if (labels.any { l ->
                            (t != null && t.length < 36 && t.contains(l, true)) ||
                                (d != null && d.length < 36 && d.contains(l, true))
                        }) {
                        containsHits.add(n)
                    }
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        val pick = exactHits.firstOrNull() ?: containsHits.firstOrNull() ?: return false
        var x: AccessibilityNodeInfo? = pick
        while (x != null) {
            if (x.isClickable && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            x = x.parent
        }
        pick.getBoundsInScreen(r)
        return if (r.width() > 0 && r.height() > 0) tap(r.centerX().toFloat(), r.centerY().toFloat()) else false
    }

    /** Tap the center contact/group title in WhatsApp's top bar to open Contact/Business Info. */
    fun clickTopBarCenter(expectedName: String = ""): Boolean {
        val root = rootInActiveWindow ?: return false
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val maxY = (h * 0.19f).toInt()
        val minX = (w * 0.13f).toInt()
        val maxX = (w * 0.72f).toInt()
        val r = Rect()
        val q = expectedName.trim()
        val firstWord = q.split(Regex("\\s+")).firstOrNull()?.takeIf { it.length >= 2 } ?: q

        var namedNode: AccessibilityNodeInfo? = null
        var centerNode: AccessibilityNodeInfo? = null
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || namedNode != null) return
            if (n.isVisibleToUser) {
                n.getBoundsInScreen(r)
                if (r.top in 0..maxY && r.centerX() in minX..maxX && r.width() > 0 && r.height() > 0) {
                    val t = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()
                    if (t.isNotEmpty() && !t.equals("Navigate up", true) && !t.equals("Back", true)) {
                        if (q.isNotEmpty() && (t.contains(q, true) || t.contains(firstWord, true))) {
                            namedNode = n
                            return
                        }
                        if (centerNode == null && r.width() > (w * 0.12f)) {
                            centerNode = n
                        }
                    }
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        val pick = namedNode ?: centerNode
        if (pick != null) {
            var x: AccessibilityNodeInfo? = pick
            while (x != null) {
                if (x.isClickable && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                x = x.parent
            }
            pick.getBoundsInScreen(r)
            if (r.width() > 0 && r.height() > 0) return tap(r.centerX().toFloat(), r.centerY().toFloat())
        }
        // Fallback: tap center-top header where contact name sits in WhatsApp
        return tap(w * 0.40f, h * 0.088f)
    }

    /** True ONLY when an actual WhatsApp / WhatsApp Business incoming/ringing/ongoing call window is active (never NOVA itself). */
    fun isWhatsAppCallActive(): Boolean {
        val root = rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == packageName) return false
        if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b" && pkg != "com.android.systemui") return false
        val txt = dumpText(1400).lowercase()
        if (txt.isBlank()) return false
        if (pkg == "com.android.systemui") {
            return txt.contains("tap to return to call") || txt.contains("return to call")
        }
        if (voiceReady()) return false
        val hasStrongCallUi = txt.contains("end call") || txt.contains("turn off video") ||
            txt.contains("tap to return to call") || txt.contains("return to call") ||
            txt.contains("whatsapp voice call") || txt.contains("whatsapp video call") ||
            (txt.contains("speaker") && txt.contains("mute")) ||
            ((txt.contains("calling") || txt.contains("ringing")) && (txt.contains("mute") || txt.contains("speaker") || txt.contains("end-to-end encrypted")))
        return hasStrongCallUi
    }

    /** True once WhatsApp call timer (e.g. 00:05) starts ticking — meaning the caller picked up. */
    fun isWhatsAppCallConnected(): Boolean {
        val root = rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b" && pkg != "com.android.systemui") return false
        val txt = dumpText(1200).lowercase()
        if (txt.contains("tap to return to call") || txt.contains("return to call")) return true
        if (voiceReady()) return false
        val hasTimer = Regex("\\b\\d{1,2}:\\d{2}\\b").containsMatchIn(txt)
        val hasControls = txt.contains("end call") || txt.contains("mute") || txt.contains("speaker")
        return hasTimer && hasControls && !txt.contains("calling") && !txt.contains("ringing")
    }

    /** Taps the on-screen Speaker button in WhatsApp or Dialer call UI if it is not already selected/ON. */
    fun ensureUiSpeakerOn(): Boolean {
        val root = rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg == packageName) return false
        val targets = listOf("turn speaker on", "turn speaker off", "speakerphone", "speaker", "loudspeaker", "switch to speaker")
        var match: AccessibilityNodeInfo? = null
        val dm = resources.displayMetrics
        val minBottomTop = (dm.heightPixels * 0.75f).toInt()
        val bottomButtons = ArrayList<Pair<AccessibilityNodeInfo, Rect>>()
        val rTmp = Rect()

        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            if (n.isVisibleToUser) {
                val t = n.text?.toString()?.trim()?.lowercase().orEmpty()
                val d = n.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                val id = n.viewIdResourceName?.lowercase().orEmpty()
                if (match == null) {
                    if (d == "turn speaker off" || t == "turn speaker off") {
                        match = n
                    } else if (id.endsWith("speaker_btn") || id.endsWith("audio_route_button") || id.endsWith("speaker")) {
                        match = n
                    } else if (targets.any { it == t || it == d || d.contains(it) || t.contains(it) }) {
                        match = n
                    }
                }
                if (n.isClickable) {
                    n.getBoundsInScreen(rTmp)
                    if (rTmp.top >= minBottomTop && rTmp.width() in 40..(dm.widthPixels / 2) && rTmp.height() > 40) {
                        bottomButtons.add(n to Rect(rTmp))
                    }
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)

        var node = match
        if (node == null && (pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b") && bottomButtons.size >= 4) {
            val sorted = bottomButtons.distinctBy { it.second.centerX() }.sortedBy { it.second.centerX() }
            // In WhatsApp call UI: [More, Speaker, Video, Mute, End] -> Speaker is index 1 (around x ~ 29% width)
            val cand = sorted.firstOrNull { (_, r) ->
                val cx = r.centerX().toFloat() / dm.widthPixels.coerceAtLeast(1)
                cx in 0.19f..0.41f
            } ?: sorted.getOrNull(1)
            if (cand != null) {
                val label = ((cand.first.contentDescription ?: cand.first.text)?.toString() ?: "").lowercase()
                if (!label.contains("end") && !label.contains("mute") && !label.contains("more") && !label.contains("video")) {
                    node = cand.first
                }
            }
        }
        val targetNode = node ?: return false

        val desc = (targetNode.contentDescription ?: targetNode.text)?.toString()?.lowercase().orEmpty()
        val p = targetNode.parent
        val alreadyOn = desc.contains("turn speaker off") ||
            (!desc.contains("turn speaker on") && (targetNode.isSelected || targetNode.isChecked || p?.isSelected == true || p?.isChecked == true))
        if (alreadyOn) return true

        val r = Rect()
        targetNode.getBoundsInScreen(r)
        // Always prefer real touch tap when coordinates exist — WhatsApp VoIP overlay ignores ACTION_CLICK on some OEMs
        if (r.width() > 0 && r.height() > 0) {
            if (tap(r.centerX().toFloat(), r.centerY().toFloat())) return true
        }
        var cur: AccessibilityNodeInfo? = targetNode
        while (cur != null) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent
        }
        return false
    }

    private fun looksLikeIncomingCallUi(pkg: String): Pair<Boolean, Boolean> {
        val txt = dumpText(1200).lowercase()
        if (txt.isBlank()) return false to false
        val isWa = pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b"
        val hasIncomingWords = txt.contains("incoming voice call") || txt.contains("incoming video call") ||
            txt.contains("incoming call") || txt.contains("whatsapp voice call") ||
            txt.contains("whatsapp video call") || txt.contains("swipe up to answer") ||
            txt.contains("slide up to answer")
        val hasAnswerAndDecline = (txt.contains("answer") || txt.contains("accept")) &&
            (txt.contains("decline") || txt.contains("reject"))
        return (hasIncomingWords || hasAnswerAndDecline) to isWa
    }

    private fun extractIncomingCallerName(): String {
        val lines = dumpText(800).lines().map { it.trim() }.filter { it.isNotEmpty() }
        val ignore = setOf("incoming", "voice call", "video call", "answer", "accept", "decline", "reject", "message", "remind", "whatsapp")
        return lines.firstOrNull { line ->
            val low = line.lowercase()
            line.length in 2..40 && ignore.none { low.contains(it) }
        } ?: ""
    }

    fun answerCallUiFallback(isWhatsApp: Boolean): Boolean {
        if (clickExact(listOf("Answer", "Accept", "Pick up", "Audio", "Answer call"))) return true
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val txt = dumpText(800).lowercase()
        if (isWhatsApp || txt.contains("swipe") || txt.contains("slide") || txt.contains("incoming")) {
            // WhatsApp & ColorOS incoming call swipe-up gesture on center/right green button
            return swipe(w * 0.5f, h * 0.84f, w * 0.5f, h * 0.32f, 450)
        }
        return false
    }

    /** Screen ke elements: label [clickable] @x,y  - model isse tap ki jagah dhoondta hai. */
    fun dump(): String {
        val root = rootInActiveWindow ?: return "Screen padh nahi paya (koi window nahi)."
        val sb = StringBuilder("app: ${root.packageName}\n")
        var count = 0
        val r = Rect()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || count >= 90) return
            val label = (n.text ?: n.contentDescription)?.toString()
            if (!label.isNullOrBlank() || n.isClickable) {
                n.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0 && n.isVisibleToUser) {
                    sb.append("- ").append(label?.take(60) ?: "(no label)")
                    if (n.isClickable) sb.append(" [clickable]")
                    sb.append(" @").append(r.centerX()).append(',').append(r.centerY()).append('\n')
                    count++
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return sb.toString()
    }

    /** Exact naam (text ya content-description) wala button dhoondh kar dabata hai, e.g. WhatsApp ka "Send". */
    fun clickExact(labels: List<String>): Boolean {
        val root = rootInActiveWindow ?: return false
        val found = arrayOfNulls<AccessibilityNodeInfo>(1)
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || found[0] != null) return
            val t = n.text?.toString()?.trim(); val d = n.contentDescription?.toString()?.trim()
            if (n.isVisibleToUser && labels.any { it.equals(t, true) || it.equals(d, true) }) { found[0] = n; return }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        val n = found[0] ?: return false
        var x: AccessibilityNodeInfo? = n
        while (x != null) { if (x.isClickable && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true; x = x.parent }
        val r = Rect(); n.getBoundsInScreen(r)
        return if (r.width() > 0 && r.height() > 0) tap(r.centerX().toFloat(), r.centerY().toFloat()) else false
    }

    fun hasEditableField(): Boolean {
        val root = rootInActiveWindow ?: return false
        return findEditable(root) != null
    }

    private fun findPinDigitNode(root: AccessibilityNodeInfo?, digit: Char): AccessibilityNodeInfo? {
        if (root == null) return null
        val dStr = digit.toString()
        var found: AccessibilityNodeInfo? = null
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || found != null) return
            if (n.isVisibleToUser) {
                val t = n.text?.toString()?.trim() ?: ""
                val d = n.contentDescription?.toString()?.trim() ?: ""
                val id = n.viewIdResourceName?.lowercase() ?: ""
                val matchText = t == dStr || t.startsWith("$dStr\n") || t.startsWith("$dStr ")
                val matchDesc = d == dStr || d.startsWith("$dStr,") || d.startsWith("$dStr ")
                val matchId = id.endsWith("key$dStr") || id.endsWith("digit_$dStr") || id.endsWith("pin_$dStr")
                if (matchText || matchDesc || matchId) { found = n; return }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return found
    }

    fun hasPinDigit(digit: Char): Boolean = findPinDigitNode(rootInActiveWindow, digit) != null

    fun clickPinDigit(digit: Char): Boolean {
        val n = findPinDigitNode(rootInActiveWindow, digit) ?: return false
        var x: AccessibilityNodeInfo? = n
        while (x != null) { if (x.isClickable && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true; x = x.parent }
        val r = Rect(); n.getBoundsInScreen(r)
        return if (r.width() > 0 && r.height() > 0) tap(r.centerX().toFloat(), r.centerY().toFloat()) else false
    }

    fun clickEnterKey(): Boolean {
        if (clickExact(listOf("Enter", "OK", "Done", "Unlock", "Confirm", "Submit", "Next", "Go", "enter", "ok", "done", "→", "✓", "✔"))) return true
        val root = rootInActiveWindow ?: return false
        var found: AccessibilityNodeInfo? = null
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || found != null) return
            if (n.isVisibleToUser) {
                val id = n.viewIdResourceName?.lowercase() ?: ""
                if (id.endsWith("key_enter") || id.endsWith("enter_key") || id.endsWith("btn_enter") ||
                    id.endsWith("ok_button") || id.endsWith("key_pos_ime_action") || id.endsWith("ime_enter") ||
                    id.endsWith("password_confirm") || id.endsWith("done_button")) {
                    found = n; return
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        val n = found ?: return false
        var x: AccessibilityNodeInfo? = n
        while (x != null) { if (x.isClickable && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true; x = x.parent }
        val r = Rect(); n.getBoundsInScreen(r)
        return if (r.width() > 0 && r.height() > 0) tap(r.centerX().toFloat(), r.centerY().toFloat()) else false
    }

    fun submitImeOnlyOnce(): Boolean {
        val root = rootInActiveWindow ?: return false
        if (Build.VERSION.SDK_INT >= 30) {
            val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root)
            if (target != null) return target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return false
    }

    fun submitImeOrEnter(): Boolean {
        if (clickEnterKey()) return true
        return submitImeOnlyOnce()
    }

    /** Screen ka poora dikhta text (lamba reply padhne ke liye, jaise Gemini ka jawab). */
    fun dumpText(max: Int = 3500): String {
        val root = rootInActiveWindow ?: return ""
        val sb = StringBuilder(); var last = ""
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || sb.length >= max) return
            val t = (n.text ?: n.contentDescription)?.toString()?.trim()
            if (!t.isNullOrEmpty() && t != last && n.isVisibleToUser) { sb.append(t).append('\n'); last = t }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return sb.toString().take(max)
    }

    /** Screenshot (Android 11+): model ko "dikhane" ke liye. */
    fun takeBitmap(): Bitmap? {
        if (Build.VERSION.SDK_INT < 30) return null
        val latch = CountDownLatch(1); val out = AtomicReference<Bitmap?>(null)
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                try {
                    val hb = r.hardwareBuffer
                    val b = Bitmap.wrapHardwareBuffer(hb, r.colorSpace)
                    out.set(b?.copy(Bitmap.Config.ARGB_8888, false)); b?.recycle(); hb.close()
                } catch (_: Exception) {}
                latch.countDown()
            }
            override fun onFailure(code: Int) { latch.countDown() }
        })
        latch.await(6, TimeUnit.SECONDS)
        return out.get()
    }

    // ================= v18: YouTube - pehla (ad nahi) matching video chalao =================
    private fun collectVideos(n: AccessibilityNodeInfo?, out: MutableList<Pair<AccessibilityNodeInfo, String>>, depth: Int = 0) {
        if (n == null || depth > 28) return
        val d = n.contentDescription?.toString() ?: ""
        if (d.length > 20 && (d.contains("play video", true) || (d.contains("views", true) && (d.contains("minutes", true) || d.contains("seconds", true) || d.contains("ago", true))))) out.add(n to d)
        for (i in 0 until n.childCount) collectVideos(n.getChild(i), out, depth + 1)
    }

    private fun clickableAncestor(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var c = n; var k = 0
        while (c != null && k < 7) { if (c.isClickable) return c; c = c.parent; k++ }
        return n
    }

    /** Background thread se bulao. Ad/sponsored skip, naam match dekhkar click, phir 2 baar check ke chal raha hai. */
    fun playFirstMatch(query: String): String {
        val words = query.lowercase().split(Regex("[^a-z0-9\u0600-\u06FF]+")).filter { it.length >= 2 }
        val deadline = System.currentTimeMillis() + 16_000L
        while (System.currentTimeMillis() < deadline) {
            val root = rootInActiveWindow
            if (root != null && (root.packageName?.toString() ?: "").contains("youtube")) {
                val cands = ArrayList<Pair<AccessibilityNodeInfo, String>>()
                collectVideos(root, cands)
                val ok = cands.filter { (_, d) -> val l = d.lowercase(); !(l.contains("sponsored") || l.contains("advert") || l.contains("promoted") || l.startsWith("ad ") || l.contains(" ad ·") || l.contains("ad •") || l.contains("shopping")) }
                if (ok.isNotEmpty()) {
                    val scored = ok.map { it to words.count { w -> it.second.lowercase().contains(w) } }
                    val pick = scored.firstOrNull { it.second >= maxOf(1, (words.size + 1) / 2) } ?: scored.first()
                    val node = clickableAncestor(pick.first.first)
                    if (node != null && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        Thread.sleep(2500)
                        return "Chal raha hai: " + pick.first.second.substringBefore(" - ").take(90) + (if (pick.second > 0) "" else " (naam match nahi mila, pehla non-ad liya)")
                    }
                }
            }
            Thread.sleep(500)
        }
        return "YouTube par koi video nahi mila (net band ho sakta hai)"
    }
}
