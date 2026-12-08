package com.nova.app

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.WallpaperManager
import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.telecom.Call
import android.telecom.CallScreeningService
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Feature 56: Quick Settings Tile to open NOVA or NOVA Hub from notification shade. */
class NovaTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (LiveService.isRunning()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = "NOVA"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = android.app.PendingIntent.getActivity(this, 801, i, android.app.PendingIntent.FLAG_IMMUTABLE)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }
}

/** Feature 42: Device Admin Receiver (strictly optional, removable anytime in NOVA Settings). */
class NovaDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        NovaRepo.logConsent(context, "device_admin", true, "Device Admin enabled by user")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        NovaRepo.logConsent(context, "device_admin", false, "Device Admin disabled by user")
    }
}

/** Feature 36: Local Privacy DNS / Loopback Tracker Shield VPN Service for NOVA Browser & device. */
class NovaVpnService : VpnService() {
    companion object {
        @Volatile var running = false
        fun start(ctx: Context) {
            ctx.startService(Intent(ctx, NovaVpnService::class.java).setAction("START"))
        }
        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, NovaVpnService::class.java).setAction("STOP"))
        }
    }

    private var tun: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            try { tun?.close() } catch (_: Exception) {}
            tun = null
            running = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_STICKY
        try {
            val builder = Builder()
                .setSession("NOVA Privacy Shield")
                .addAddress("10.111.222.1", 30)
                .addDnsServer("1.1.1.1")
                .addDnsServer("9.9.9.9")
                .addAllowedApplication(packageName)
            tun = builder.establish()
            running = tun != null
        } catch (_: Throwable) {
            running = false
        }
        return START_STICKY
    }

    override fun onDestroy() {
        try { tun?.close() } catch (_: Exception) {}
        running = false
        super.onDestroy()
    }
}

/** Feature 84: Local Caller ID & Spam Blocker via Android CallScreeningService. */
class NovaCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val enabled = getSharedPreferences("nova", MODE_PRIVATE).getBoolean("feat_spam_blocker", false)
        val num = callDetails.handle?.schemeSpecificPart ?: ""
        val blockedRaw = getSharedPreferences("nova", MODE_PRIVATE).getString("spam_blocklist", "") ?: ""
        val blocked = blockedRaw.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val isSpam = enabled && num.isNotBlank() && blocked.any { num.endsWith(it) || it == num }
        val resp = CallResponse.Builder()
            .setDisallowCall(isSpam)
            .setRejectCall(isSpam)
            .setSkipNotification(isSpam)
            .build()
        respondToCall(callDetails, resp)
    }
}

/** Feature 73: Screen Recorder Foreground Service (MediaProjection + user consent). */
class ScreenRecordService : android.app.Service() {
    companion object {
        @Volatile var recording = false
        @Volatile var lastPath = ""
        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, ScreenRecordService::class.java).setAction("STOP"))
        }
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            cleanup()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val code = intent?.getIntExtra("code", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("data", Intent::class.java)
        else @Suppress("DEPRECATION") intent?.getParcelableExtra("data")
        if (code != Activity.RESULT_OK || data == null) { stopSelf(); return START_NOT_STICKY }

        val chId = "nova_rec"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(chId, "Screen Recorder", NotificationManager.IMPORTANCE_LOW))
        val notif = Notification.Builder(this, chId)
            .setContentTitle("NOVA Screen Recorder")
            .setContentText("Recording screen (tap in NOVA Hub to stop)")
            .setSmallIcon(R.mipmap.ic_launcher)
            .build()
        startForeground(940, notif)

        try {
            val dm = resources.displayMetrics
            val w = minOf(dm.widthPixels, 1080)
            val h = minOf(dm.heightPixels, 1920)
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "NOVA-Records").apply { mkdirs() }
            val out = File(dir, "nova_rec_${System.currentTimeMillis()}.mp4")
            lastPath = out.absolutePath

            val mr = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
            mr.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setOutputFile(out.absolutePath)
            mr.setVideoSize(w, h)
            mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            mr.setVideoEncodingBitRate(4_000_000)
            mr.setVideoFrameRate(30)
            mr.prepare()
            recorder = mr

            val mpm = getSystemService(MediaProjectionManager::class.java)
            val mp = mpm.getMediaProjection(code, data)
            projection = mp
            virtualDisplay = mp?.createVirtualDisplay("nova_screen", w, h, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, mr.surface, null, null)
            mr.start()
            recording = true
        } catch (_: Throwable) {
            cleanup()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun cleanup() {
        recording = false
        try { recorder?.stop() } catch (_: Throwable) {}
        try { recorder?.release() } catch (_: Throwable) {}
        try { virtualDisplay?.release() } catch (_: Throwable) {}
        try { projection?.stop() } catch (_: Throwable) {}
        recorder = null; virtualDisplay = null; projection = null
    }
}

/** Features 52 & 53: Charging Broadcast Receiver + Lock-Screen Charging Animation Activity. */
class ChargingReceiver : BroadcastReceiver() {
    companion object {
        private const val CH_ID = "nova_charge"
        private const val NOTIF_ID = 941
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BATTERY_CHANGED -> {
                SystemSecurityTools.ChargeTracker.onBatteryChanged(context, intent)
                return
            }
            Intent.ACTION_POWER_DISCONNECTED -> {
                SystemSecurityTools.ChargeTracker.onPlugEvent(context, false)
                try { context.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID) } catch (_: Throwable) {}
                return
            }
            Intent.ACTION_POWER_CONNECTED -> {
                SystemSecurityTools.ChargeTracker.onPlugEvent(context, true)
                val prefs = context.getSharedPreferences("nova", Context.MODE_PRIVATE)
                if (!prefs.getBoolean("feat_charging_anim", true)) return

                val nm = try { context.getSystemService(NotificationManager::class.java) } catch (_: Throwable) { null }
                try { nm?.cancel(NOTIF_ID) } catch (_: Throwable) {}

                val isNovaWallpaper = try {
                    WallpaperManager.getInstance(context).wallpaperInfo?.packageName == context.packageName
                } catch (_: Throwable) { false }

                // Wallpaper active -> show directly on lock-screen/home wallpaper without sticky notification or screen wake lock
                if (isNovaWallpaper) return

                // Fallback when NOVA live wallpaper isn't set: brief 4s auto-cancelling notification (never keeps screen on)
                try {
                    if (nm != null) {
                        nm.createNotificationChannel(
                            NotificationChannel(CH_ID, "Charging Status", NotificationManager.IMPORTANCE_LOW).apply {
                                setShowBadge(false)
                            }
                        )
                        val st = SystemSecurityTools.ChargeTracker.sample(context, forceHardware = true)
                        val pi = PendingIntent.getActivity(
                            context,
                            NOTIF_ID,
                            Intent(context, ChargingActivity::class.java)
                                .putExtra("auto_close", true)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        val notif = Notification.Builder(context, CH_ID)
                            .setSmallIcon(R.mipmap.ic_launcher)
                            .setContentTitle("⚡ Charging ${st.displayLevel}% (${st.pluggedLabel})")
                            .setContentText("Full in ${st.etaFormatted} • Measuring real speed")
                            .setAutoCancel(true)
                            .setTimeoutAfter(4000L)
                            .setContentIntent(pi)
                            .build()
                        nm.notify(NOTIF_ID, notif)
                    }
                } catch (_: Throwable) {}
            }
        }
    }
}

class ChargingActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private var openedAtMs = 0L
    private val autoCloseRunnable = Runnable { finish() }

    private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        // Never keep screen forced ON so normal system display timeout turns off the screen
        @Suppress("DEPRECATION")
        window.clearFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        openedAtMs = SystemClock.elapsedRealtime()
        SystemSecurityTools.ChargeTracker.sample(this, forceHardware = true)

        if (intent?.getBooleanExtra("auto_close", false) == true) {
            h.postDelayed(autoCloseRunnable, 4000L)
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#040812"))
        }
        val canvasView = ChargingOverlayView(this) {
            if (SystemClock.elapsedRealtime() - openedAtMs > 1500L) {
                finish()
            }
        }
        root.addView(canvasView, FrameLayout.LayoutParams(-1, -1))

        val closeBtn = Button(this).apply {
            text = "Dismiss"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            contentDescription = "Close charging screen"
            minimumWidth = dp(156)
            minimumHeight = dp(48)
            setTextColor(Color.parseColor("#04101A"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#00E5FF"))
                cornerRadius = dp(24).toFloat()
            }
            setOnClickListener { finish() }
        }
        val btnLp = FrameLayout.LayoutParams(-2, dp(48), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(42)
        }
        root.addView(closeBtn, btnLp)
        setContentView(root)
    }

    override fun onDestroy() {
        h.removeCallbacks(autoCloseRunnable)
        super.onDestroy()
    }

    private class ChargingOverlayView(
        ctx: Context,
        private val onUnplugged: () -> Unit
    ) : View(ctx) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
        private val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        private val sans = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        private val rf = RectF()
        private val startMs = SystemClock.elapsedRealtime()
        private var unplugNotified = false

        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val W = width.toFloat()
            val H = height.toFloat()
            if (W <= 0f || H <= 0f) return
            val u = min(W, H) / 360f
            val now = SystemClock.elapsedRealtime()
            val t = (now - startMs) / 1000f
            val st = SystemSecurityTools.ChargeTracker.sample(context)

            if (!st.charging && !unplugNotified && now - startMs > 1600L) {
                unplugNotified = true
                post { onUnplugged() }
            }

            // Deep glowing cyber backdrop
            fill.shader = RadialGradient(
                W / 2f, H * 0.42f, maxOf(W, H) * 0.72f,
                intArrayOf(Color.parseColor("#0D263E"), Color.parseColor("#071222"), Color.parseColor("#03060E")),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, W, H, fill)
            fill.shader = null

            val cx = W / 2f
            val cy = H * 0.39f
            val orbR = 96f * u

            // Rollover celebration pulse when displayLevel increments (e.g. 15% -> 16% -> 17%)
            val rollAge = now - st.justRolledAtMs
            val rollFlash = if (st.justRolledAtMs > 0L && rollAge in 0L..900L) 1f - rollAge / 900f else 0f

            // Rising energy particles into the orb
            for (i in 0 until 24) {
                val p = ((t * (0.45f + (i % 5) * 0.11f) + i * 0.137f) % 1f)
                val px = cx + sin(i * 1.9 + p * 4.0).toFloat() * (34f + (i % 4) * 18f) * u
                val py = (cy + orbR + 130f * u) - p * (150f * u)
                val alpha = ((1f - p) * sin(p * Math.PI).toFloat() * 220f).toInt().coerceIn(0, 255)
                fill.color = if (i % 2 == 0) Color.argb(alpha, 0, 229, 255) else Color.argb(alpha, 0, 255, 156)
                c.drawCircle(px, py, (2.2f + (i % 3) * 1.1f) * u, fill)
            }

            // Outer ambient halo
            fill.shader = RadialGradient(
                cx, cy, orbR * (1.45f + rollFlash * 0.25f),
                intArrayOf(
                    Color.argb((65 + (rollFlash * 95).toInt()).coerceIn(0, 255), 0, 255, 180),
                    Color.argb(0, 0, 229, 255)
                ),
                null,
                Shader.TileMode.CLAMP
            )
            c.drawCircle(cx, cy, orbR * 1.6f, fill)
            fill.shader = null

            // Track ring
            stroke.strokeWidth = 10f * u
            stroke.color = Color.argb(48, 255, 255, 255)
            c.drawCircle(cx, cy, orbR, stroke)

            // Main battery progress arc
            rf.set(cx - orbR, cy - orbR, cx + orbR, cy + orbR)
            stroke.shader = SweepGradient(
                cx, cy,
                intArrayOf(Color.parseColor("#00E5FF"), Color.parseColor("#00FF9C"), Color.parseColor("#38BDF8"), Color.parseColor("#00E5FF")),
                null
            )
            stroke.strokeWidth = (11f + rollFlash * 4f) * u
            c.drawArc(rf, -90f, 360f * (st.displayLevel / 100f).coerceIn(0.02f, 1f), false, stroke)
            stroke.shader = null

            // Inner fast spinning 0->100 sub-cycle ring
            val innerR = orbR - 18f * u
            rf.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)
            stroke.strokeWidth = 4.5f * u
            stroke.color = Color.argb(45, 0, 229, 255)
            c.drawCircle(cx, cy, innerR, stroke)
            stroke.color = Color.parseColor("#00FF9C")
            val spinStart = (t * 140f) % 360f
            c.drawArc(rf, spinStart, (360f * st.subProgress).coerceAtLeast(14f), false, stroke)

            // Center Battery Percentage (increments 15 -> 16 -> 17 on each 100 count!)
            tp.textAlign = Paint.Align.CENTER
            tp.typeface = sans
            tp.textSize = (54f + rollFlash * 8f) * u
            tp.color = if (rollFlash > 0.25f) Color.parseColor("#00FF9C") else Color.WHITE
            c.drawText("${st.displayLevel}%", cx, cy + 16f * u, tp)

            tp.typeface = mono
            tp.textSize = 11f * u
            tp.color = Color.parseColor("#00E5FF")
            c.drawText("⚡ ${st.pluggedLabel.uppercase()} CHARGING", cx, cy - 34f * u, tp)

            // Rollover badge if just incremented
            if (rollFlash > 0.05f) {
                tp.textSize = 12f * u
                tp.color = Color.argb((rollFlash * 255).toInt(), 0, 255, 156)
                c.drawText("+1% REACHED!", cx, cy + 40f * u, tp)
            } else {
                tp.textSize = 10.5f * u
                tp.color = Color.parseColor("#94A3B8")
                c.drawText("SYSTEM BATTERY: ${st.rawLevel}%", cx, cy + 40f * u, tp)
            }

            // Countdown to 100% card
            val cardTop = cy + orbR + 28f * u
            val cardW = min(W - 44f * u, 330f * u)
            val cardL = cx - cardW / 2f
            rf.set(cardL, cardTop, cardL + cardW, cardTop + 148f * u)
            fill.color = Color.argb(175, 9, 22, 42)
            c.drawRoundRect(rf, 20f * u, 20f * u, fill)
            stroke.strokeWidth = 1.4f * u
            stroke.color = Color.argb(115, 0, 229, 255)
            c.drawRoundRect(rf, 20f * u, 20f * u, stroke)

            // Full-charge reverse countdown (real 2%-calibrated pace)
            tp.typeface = mono
            tp.textSize = 10.5f * u
            tp.color = if (st.calibrated) Color.parseColor("#00E5FF") else Color.parseColor("#FBBF24")
            val paceLabel = if (st.calibrated) {
                "REAL SPEED: ${SystemSecurityTools.ChargeTracker.formatCountdown(st.msPerPercent)} / 1%"
            } else {
                "CALIBRATING REAL SPEED (${st.calibrationGained}/2%)"
            }
            c.drawText(paceLabel, cx, cardTop + 26f * u, tp)

            tp.typeface = sans
            tp.textSize = 24f * u
            tp.color = if (st.displayLevel >= 100) Color.parseColor("#00FF9C") else Color.WHITE
            val etaTxt = if (st.rawLevel >= 100) "100% FULL" else "FULL IN ${st.etaFormatted}"
            c.drawText(etaTxt, cx, cardTop + 56f * u, tp)

            // 0 -> 100 sub-percent cycle counter
            val nextPct = (st.displayLevel + 1).coerceAtMost(100)
            tp.typeface = mono
            tp.textSize = 13.5f * u
            tp.color = Color.parseColor("#00FF9C")
            val countLine = if (st.rawLevel >= 100) {
                "CYCLE COUNT: 100 / 100  •  COMPLETE"
            } else {
                String.format(Locale.US, "COUNT: %03d / 100  →  %d%%", st.subCount, nextPct)
            }
            c.drawText(countLine, cx, cardTop + 88f * u, tp)

            // Sub-cycle progress bar (0..100)
            val barL = cardL + 22f * u
            val barW = cardW - 44f * u
            val barT = cardTop + 102f * u
            val barH = 12f * u
            rf.set(barL, barT, barL + barW, barT + barH)
            fill.color = Color.argb(55, 255, 255, 255)
            c.drawRoundRect(rf, 6f * u, 6f * u, fill)

            val fillW = maxOf(barH, barW * st.subProgress.coerceIn(0f, 1f))
            rf.set(barL, barT, barL + fillW, barT + barH)
            fill.shader = LinearGradient(
                barL, barT, barL + barW, barT,
                Color.parseColor("#00E5FF"), Color.parseColor("#00FF9C"),
                Shader.TileMode.CLAMP
            )
            c.drawRoundRect(rf, 6f * u, 6f * u, fill)
            fill.shader = null

            // Health telemetry line
            tp.typeface = mono
            tp.textSize = 10.5f * u
            tp.color = Color.parseColor("#CBD5E1")
            c.drawText(
                String.format(Locale.US, "%.1f°C  •  %d mV  •  %s", st.tempC, st.voltageMv, st.healthLabel),
                cx,
                cardTop + 134f * u,
                tp
            )

            postInvalidateDelayed(33L)
        }
    }
}
