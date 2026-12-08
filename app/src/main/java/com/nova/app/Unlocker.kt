package com.nova.app

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager

/**
 * Safe Screen Lock / Auto-Unlock Manager:
 * - PIN/password is encrypted via Android Keystore (excluded from plaintext backups).
 * - Uses a single managed WakeLock that is ALWAYS released in `finally` / `lockNow()` so
 *   ColorOS/Android Keyguard display power never gets stuck in a black-screen state.
 * - Prefers clicking visible Enter/Done keys before any IME submit action on Keyguard.
 */
object Unlocker {
    private const val KEY = "lockpin"
    private val lock = Any()
    private val wlLock = Any()

    @Volatile private var activeWakeLock: PowerManager.WakeLock? = null
    @Volatile private var lastLockAt = 0L

    fun savePin(ctx: Context, pin: String) {
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit()
            .putString(KEY, if (pin.isEmpty()) "" else Crypto.enc(pin))
            .apply()
    }

    fun hasPin(ctx: Context) = !(ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getString(KEY, "") ?: "").isEmpty()
    private fun pin(ctx: Context) = Crypto.dec(ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getString(KEY, "") ?: "")

    fun isLocked(ctx: Context): Boolean = try {
        (ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
    } catch (_: Exception) { false }

    fun isScreenOn(ctx: Context): Boolean = try {
        (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
    } catch (_: Exception) { true }

    @Suppress("DEPRECATION")
    fun wake(ctx: Context, ms: Long = 12_000L) {
        synchronized(wlLock) {
            try {
                releaseWakeLocked()
                val pm = ctx.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
                val wl = pm.newWakeLock(
                    PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                    "nova:wake"
                )
                wl.setReferenceCounted(false)
                wl.acquire(ms.coerceIn(1500L, 20_000L))
                activeWakeLock = wl
            } catch (_: Exception) {}
        }
    }

    fun releaseWake() {
        synchronized(wlLock) { releaseWakeLocked() }
    }

    private fun releaseWakeLocked() {
        try {
            activeWakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        activeWakeLock = null
    }

    /** true = screen is unlocked now. Always invoke from a background thread. */
    fun unlock(ctx: Context): String = synchronized(lock) { unlockInner(ctx) }

    private fun unlockInner(ctx: Context): String {
        // Ensure SystemUI finished any recent GLOBAL_ACTION_LOCK_SCREEN transition before waking
        val sinceLock = System.currentTimeMillis() - lastLockAt
        if (sinceLock in 0..1799L) {
            Thread.sleep(1800L - sinceLock)
        }

        wake(ctx, 15_000L)
        try {
            var waited = 0
            while (!isScreenOn(ctx) && waited < 2200) {
                Thread.sleep(160)
                waited += 160
            }
            if (!isScreenOn(ctx)) {
                // Retry wakeup once cleanly before aborting (never tap a dark screen)
                wake(ctx, 12_000L)
                Thread.sleep(700)
                if (!isScreenOn(ctx)) return "Screen wake nahi ho saki (power state busy)"
            }

            Thread.sleep(450)
            if (!isLocked(ctx)) return "screen pehle se unlock hai"

            val acc = NovaAccessibilityService.instance ?: return "Accessibility ON nahi hai"
            val dm = ctx.resources.displayMetrics
            val w = dm.widthPixels.toFloat()
            val h = dm.heightPixels.toFloat()

            // Gentle upward swipe to reveal PIN/Password Keyguard
            acc.swipe(w * 0.5f, h * 0.80f, w * 0.5f, h * 0.24f, 380)
            Thread.sleep(950)
            if (!isLocked(ctx)) return "unlock ho gaya (swipe)"

            val p = pin(ctx)
            if (p.isEmpty()) {
                return "Screen lock par PIN/password hai lekin NOVA ko PIN/password nahi diya - Settings mein 'Screen Lock PIN / Password' set karo"
            }

            // Confirm Keyguard window is actually visible before injecting touches
            if (!acc.hasActiveWindow()) {
                Thread.sleep(500)
                if (!acc.hasActiveWindow() && isScreenOn(ctx)) {
                    acc.swipe(w * 0.5f, h * 0.82f, w * 0.5f, h * 0.22f, 360)
                    Thread.sleep(850)
                }
            }
            if (!isLocked(ctx)) return "unlock ho gaya (swipe)"
            if (!acc.hasActiveWindow() || !isScreenOn(ctx)) {
                return "Lock screen window ready nahi hui - safety ke liye abort kiya"
            }

            // If AOD/shade swallowed first swipe and neither keypad nor password box is up, swipe once more
            if (!acc.hasEditableField() && (!p.all { it.isDigit() } || !acc.hasPinDigit(p[0]))) {
                acc.swipe(w * 0.5f, h * 0.80f, w * 0.5f, h * 0.22f, 360)
                Thread.sleep(850)
                if (!isLocked(ctx)) return "unlock ho gaya (swipe)"
            }

            var ok = false
            if (p.all { it.isDigit() } && acc.hasPinDigit(p[0])) {
                ok = true
                for (c in p) {
                    var hit = false
                    repeat(3) {
                        if (!hit) {
                            hit = acc.clickPinDigit(c)
                            if (!hit) Thread.sleep(220)
                        }
                    }
                    if (!hit) {
                        ok = false
                        break
                    }
                    Thread.sleep(160)
                }
                Thread.sleep(320)
                if (isLocked(ctx)) acc.clickEnterKey()
            } else {
                // Safe password / custom PIN field flow (focus + click -> set text -> click Enter -> last-resort single IME action)
                acc.focusAndClickEditable()
                Thread.sleep(250)
                ok = acc.typeText(p)
                if (!ok) {
                    Thread.sleep(400)
                    acc.focusAndClickEditable()
                    Thread.sleep(200)
                    ok = acc.typeText(p)
                }
                if (ok) {
                    Thread.sleep(380)
                    if (isLocked(ctx)) {
                        val clickedEnter = acc.clickEnterKey()
                        Thread.sleep(650)
                        if (isLocked(ctx) && !clickedEnter) {
                            acc.submitImeOnlyOnce()
                            Thread.sleep(700)
                        } else if (isLocked(ctx)) {
                            acc.submitImeOnlyOnce()
                            Thread.sleep(700)
                        }
                    }
                }
            }

            var uWait = 0
            while (isLocked(ctx) && uWait < 1400) {
                Thread.sleep(200)
                uWait += 200
            }
            return if (!isLocked(ctx)) "unlock ho gaya"
            else if (!ok) "keypad/password box nahi mila (pattern lock ya alag keypad?)"
            else "PIN/password dala lekin screen khuli nahi - PIN/password ghalat to nahi?"
        } finally {
            // CRITICAL: always release WakeLock immediately so SystemUI power state cannot freeze
            releaseWake()
        }
    }

    fun lockNow(): String {
        val acc = NovaAccessibilityService.instance ?: return "Accessibility ON nahi hai"
        releaseWake()
        Thread.sleep(180)
        val ok = acc.lock()
        if (ok) lastLockAt = System.currentTimeMillis()
        return if (ok) "screen lock kar di" else "lock nahi ho saki (Android 9+ chahiye)"
    }
}
