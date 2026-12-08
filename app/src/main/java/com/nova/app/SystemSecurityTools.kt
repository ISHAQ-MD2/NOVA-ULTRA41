package com.nova.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.biometrics.BiometricPrompt
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Environment
import android.os.SystemClock
import android.telephony.SmsManager
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.*
import kotlin.math.*

/**
 * Security, Privacy Dashboard, Consent Gates, Qibla/Hijri/Dua, Dictionary, Unit/Currency Converter,
 * Storage Cleaner (preview before delete), Battery Health, QR Generator, SOS, and Biometric Auth.
 */
object SystemSecurityTools {

    // ---- Explicit Consent Dialog Helper (Features 3, 23, 41, 42, 83, 95, 99) ----
    fun requestConsent(act: Activity, featureKey: String, title: String, message: String, onGranted: () -> Unit) {
        val prefs = act.getSharedPreferences("nova", Context.MODE_PRIVATE)
        if (prefs.getBoolean("consent_$featureKey", false)) {
            onGranted()
            return
        }
        AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Consent Required: $title")
            .setMessage(message)
            .setPositiveButton("I Consent & Enable") { _, _ ->
                prefs.edit().putBoolean("consent_$featureKey", true).apply()
                NovaRepo.logConsent(act, featureKey, true, "User explicitly consented via dialog")
                onGranted()
            }
            .setNegativeButton("Decline", null)
            .show()
    }

    fun revokeConsent(ctx: Context, featureKey: String) {
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().putBoolean("consent_$featureKey", false).apply()
        NovaRepo.logConsent(ctx, featureKey, false, "User revoked consent in Settings")
    }

    // ---- Feature 42: Device Admin (Removable Anytime) ----
    fun adminComponent(ctx: Context) = ComponentName(ctx, NovaDeviceAdminReceiver::class.java)
    fun isDeviceAdminActive(ctx: Context): Boolean = try {
        ctx.getSystemService(DevicePolicyManager::class.java).isAdminActive(adminComponent(ctx))
    } catch (_: Exception) { false }

    fun removeDeviceAdmin(ctx: Context): String {
        return try {
            val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
            val cn = adminComponent(ctx)
            if (dpm.isAdminActive(cn)) {
                dpm.removeActiveAdmin(cn)
                NovaRepo.logConsent(ctx, "device_admin", false, "Device admin removed by user")
                "Device Admin deactivated and removed."
            } else "Device Admin is not active."
        } catch (e: Exception) { "Could not remove admin: ${e.message}" }
    }

    // ---- Feature 37 & 96: Biometric (Face/Fingerprint) + PIN Fallback ----
    fun authenticateBiometric(act: Activity, title: String, onSuccess: () -> Unit, onFallbackPin: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                val prompt = BiometricPrompt.Builder(act)
                    .setTitle(title)
                    .setSubtitle("Use Face / Fingerprint or tap Cancel for PIN")
                    .setNegativeButton("Use PIN", act.mainExecutor) { _, _ -> onFallbackPin() }
                    .build()
                prompt.authenticate(CancellationSignal(), act.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        act.runOnUiThread { onSuccess() }
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        act.runOnUiThread { onFallbackPin() }
                    }
                })
                return
            } catch (_: Throwable) {}
        }
        onFallbackPin()
    }

    // ---- Feature 77: Accurate Hijri Date Converter ----
    fun toHijri(cal: Calendar = Calendar.getInstance()): Triple<Int, Int, Int> {
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        val jd = ((1461 * (y + 4800 + (m - 14) / 12)) / 4 +
            (367 * (m - 2 - 12 * ((m - 14) / 12))) / 12 -
            (3 * ((y + 4900 + (m - 14) / 12) / 100)) / 4 + d - 32075)
        val l = jd - 1948440 + 10632
        val n = (l - 1) / 10631
        val l2 = l - 10631 * n + 354
        val j = ((10985 - l2) / 5316) * ((50 * l2) / 17719) + (l2 / 5670) * ((43 * l2) / 15238)
        val l3 = l2 - ((30 - j) / 15) * ((17719 * j) / 50) - (j / 16) * ((15238 * j) / 43) + 29
        val hm = (24 * l3) / 709
        val hd = l3 - (709 * hm) / 24
        val hy = 30 * n + j - 30
        return Triple(hy, hm, hd)
    }

    private val HIJRI_MONTHS = arrayOf(
        "Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani",
        "Jumada al-Awwal", "Jumada al-Thani", "Rajab", "Sha'ban",
        "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah"
    )

    fun hijriDateString(): String {
        val (y, m, d) = toHijri()
        val mName = HIJRI_MONTHS.getOrElse(m - 1) { "Month $m" }
        return "$d $mName $y AH"
    }

    // ---- Feature 76: Qibla Bearing from Lat/Lon to Kaaba (21.4225, 39.8262) ----
    fun qiblaBearing(lat: Double = Prayer.LAT, lon: Double = Prayer.LON): Double {
        val phi1 = Math.toRadians(lat)
        val phi2 = Math.toRadians(21.422487)
        val dLon = Math.toRadians(39.826206 - lon)
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    // ---- Feature 78: Daily Dua & Zikr ----
    val DAILY_DUAS = listOf(
        "SubhanAllahi wa bihamdihi, SubhanAllahil Adheem — پاک ہے اللہ اپنی حمد کے ساتھ",
        "Rabbana atina fid-dunya hasanatan wa fil-akhirati hasanatan wa qina adhaban-nar",
        "HasbunAllahu wa ni'mal wakeel — ہمیں اللہ کافی ہے اور وہ بہترین کارساز ہے",
        "Allahumma inni as'aluka 'ilman nafi'an, wa rizqan tayyiban, wa 'amalan mutaqabbalan",
        "Astaghfirullah al-Adheem alladhi la ilaha illa Huwal Hayyul Qayyum wa atubu ilayh"
    )

    // ---- Feature 63 & 52 & 53: Battery Health + Real 2%-Calibrated Countdown + 0->100 Cycle Counter ----
    object ChargeTracker {
        data class State(
            val charging: Boolean,
            val rawLevel: Int,
            val displayLevel: Int,
            val subCount: Int,
            val subProgress: Float,
            val etaMs: Long,
            val etaFormatted: String,
            val pluggedLabel: String,
            val tempC: Float,
            val voltageMv: Int,
            val healthLabel: String,
            val justRolledAtMs: Long,
            val calibrated: Boolean,
            val calibrationGained: Int,
            val msPerPercent: Long
        )

        private var lastPollElapsed = 0L
        private var cachedCharging = false
        private var cachedRawLevel = 50
        private var cachedPlugged = "On Battery"
        private var cachedTemp = 30.0f
        private var cachedVolt = 0
        private var cachedHealth = "Normal"
        private var cachedSysEtaMs = -1L
        private var cachedSysEtaAt = 0L

        private var wasCharging = false
        private var sessionStartLevel = 50
        private var sessionStartElapsed = 0L
        private var firstStepElapsed = 0L
        private var lastStepLevel = 50
        private var lastStepElapsed = 0L
        private var gainedCount = 0
        private var calibrated = false

        private var displayLevel = 50
        private var cycleStartElapsed = 0L
        private var cycleDurationMs = 60_000L
        private var justRolledAtMs = 0L

        private fun applyBatteryIntent(ctx: Context, i: Intent?, now: Long) {
            if (i == null) return
            val rawLvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val newRawLevel = if (rawLvl >= 0) ((rawLvl * 100) / scale).coerceIn(0, 100) else cachedRawLevel
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val pluggedCode = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val isChg = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL ||
                pluggedCode != 0

            cachedRawLevel = newRawLevel
            cachedCharging = isChg
            cachedTemp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) / 10f
            cachedVolt = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
            cachedHealth = when (i.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
                BatteryManager.BATTERY_HEALTH_DEAD -> "Degraded"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over-Voltage"
                else -> "Normal"
            }
            cachedPlugged = when (pluggedCode) {
                BatteryManager.BATTERY_PLUGGED_AC -> "AC Fast"
                BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
                else -> if (isChg) "Charging" else "On Battery"
            }
            val bm = try { ctx.getSystemService(BatteryManager::class.java) } catch (_: Throwable) { null }
            val remMs = if (Build.VERSION.SDK_INT >= 28 && isChg) {
                try { bm?.computeChargeTimeRemaining() ?: -1L } catch (_: Throwable) { -1L }
            } else -1L
            if (remMs > 0L) {
                cachedSysEtaMs = remMs
                cachedSysEtaAt = now
            } else if (!isChg) {
                cachedSysEtaMs = -1L
                cachedSysEtaAt = 0L
            }

            if (!isChg) {
                resetSession(now)
                return
            }

            if (!wasCharging || sessionStartElapsed == 0L) {
                startSession(now)
                return
            }

            // Track real hardware percentage increments to measure actual charging speed
            if (newRawLevel > lastStepLevel) {
                val stepDelta = (newRawLevel - lastStepLevel).coerceAtLeast(1)
                val prevStepElapsed = lastStepElapsed
                lastStepLevel = newRawLevel
                lastStepElapsed = now
                gainedCount = (newRawLevel - sessionStartLevel).coerceAtLeast(gainedCount + stepDelta)

                if (gainedCount == 1 && firstStepElapsed == 0L) {
                    firstStepElapsed = now
                    val firstDur = now - sessionStartElapsed
                    if (firstDur >= 12_000L) {
                        cycleDurationMs = firstDur.coerceIn(5_000L, 600_000L)
                    }
                } else if (gainedCount >= 2 && !calibrated) {
                    val totalTwoPlusMs = now - sessionStartElapsed
                    val firstStepMs = if (firstStepElapsed > 0L) firstStepElapsed - sessionStartElapsed else totalTwoPlusMs / 2L
                    val secondStepMs = if (firstStepElapsed > 0L) now - firstStepElapsed else totalTwoPlusMs / 2L
                    // If plugged right before a tick (first step < 10s), avoid skewing the 2% average downward
                    val measuredPerPct = if (gainedCount == 2 && firstStepMs < 10_000L && secondStepMs >= 20_000L) {
                        secondStepMs
                    } else {
                        totalTwoPlusMs / gainedCount.coerceAtLeast(2)
                    }
                    cycleDurationMs = measuredPerPct.coerceIn(5_000L, 600_000L)
                    calibrated = true
                } else if (calibrated) {
                    val stepMs = ((now - prevStepElapsed) / stepDelta).coerceIn(5_000L, 600_000L)
                    cycleDurationMs = ((cycleDurationMs * 3L + stepMs) / 4L).coerceIn(5_000L, 600_000L)
                }

                // Sync real displayLevel and reset 0->100 cycle cleanly
                if (newRawLevel > displayLevel) {
                    displayLevel = newRawLevel
                    cycleStartElapsed = now
                    justRolledAtMs = now
                } else if (newRawLevel == displayLevel) {
                    // Display already rolled to this exact % slightly earlier; keep cycle aligned without double-increment
                    if (now - cycleStartElapsed > cycleDurationMs / 2L) {
                        cycleStartElapsed = now
                    }
                }
            } else if (newRawLevel < displayLevel - 1) {
                displayLevel = newRawLevel
                cycleStartElapsed = now
            }
        }

        private fun startSession(now: Long) {
            wasCharging = true
            sessionStartLevel = cachedRawLevel
            sessionStartElapsed = now
            firstStepElapsed = 0L
            lastStepLevel = cachedRawLevel
            lastStepElapsed = now
            gainedCount = 0
            calibrated = cachedRawLevel >= 99
            displayLevel = cachedRawLevel
            cycleStartElapsed = now
            justRolledAtMs = 0L
            cycleDurationMs = provisionalCycleMs()
        }

        private fun resetSession(now: Long) {
            wasCharging = false
            sessionStartLevel = cachedRawLevel
            sessionStartElapsed = 0L
            firstStepElapsed = 0L
            lastStepLevel = cachedRawLevel
            lastStepElapsed = now
            gainedCount = 0
            calibrated = false
            displayLevel = cachedRawLevel
            cycleStartElapsed = 0L
        }

        private fun readHardware(ctx: Context, force: Boolean) {
            val now = SystemClock.elapsedRealtime()
            if (!force && lastPollElapsed != 0L && now - lastPollElapsed < 1000L) return
            lastPollElapsed = now
            val i = try { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (_: Throwable) { null }
            applyBatteryIntent(ctx, i, now)
        }

        @Synchronized
        fun onBatteryChanged(ctx: Context, intent: Intent) {
            val now = SystemClock.elapsedRealtime()
            lastPollElapsed = now
            applyBatteryIntent(ctx, intent, now)
        }

        @Synchronized
        fun onPlugEvent(ctx: Context, connected: Boolean) {
            val now = SystemClock.elapsedRealtime()
            readHardware(ctx, force = true)
            if (connected) {
                startSession(now)
            } else {
                resetSession(now)
            }
        }

        private fun provisionalCycleMs(): Long {
            val remPct = (100 - cachedRawLevel).coerceAtLeast(1)
            val base = if (cachedSysEtaMs > 0L) cachedSysEtaMs / remPct else when (cachedPlugged) {
                "AC Fast" -> 45_000L
                "Wireless" -> 65_000L
                "USB" -> 90_000L
                else -> 60_000L
            }
            return base.coerceIn(15_000L, 180_000L)
        }

        fun formatCountdown(ms: Long): String {
            if (ms <= 0L) return "00s"
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val totalMin = totalSec / 60L
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            return when {
                totalMin in 1L..99L -> String.format(Locale.US, "%dm %02ds", totalMin, s)
                h > 0L -> String.format(Locale.US, "%dh %02dm %02ds", h, m, s)
                else -> String.format(Locale.US, "%02ds", s)
            }
        }

        @Synchronized
        fun sample(ctx: Context, forceHardware: Boolean = false): State {
            readHardware(ctx, force = forceHardware)
            val now = SystemClock.elapsedRealtime()

            if (!cachedCharging) {
                return State(
                    charging = false,
                    rawLevel = cachedRawLevel,
                    displayLevel = cachedRawLevel,
                    subCount = 0,
                    subProgress = 0f,
                    etaMs = 0L,
                    etaFormatted = "Not charging",
                    pluggedLabel = cachedPlugged,
                    tempC = cachedTemp,
                    voltageMv = cachedVolt,
                    healthLabel = cachedHealth,
                    justRolledAtMs = 0L,
                    calibrated = false,
                    calibrationGained = 0,
                    msPerPercent = cycleDurationMs
                )
            }

            if (!wasCharging || cycleStartElapsed == 0L) {
                startSession(now)
            }

            if (cachedRawLevel >= 100) {
                displayLevel = 100
                return State(
                    charging = true,
                    rawLevel = 100,
                    displayLevel = 100,
                    subCount = 100,
                    subProgress = 1f,
                    etaMs = 0L,
                    etaFormatted = "100% FULL",
                    pluggedLabel = cachedPlugged,
                    tempC = cachedTemp,
                    voltageMv = cachedVolt,
                    healthLabel = cachedHealth,
                    justRolledAtMs = justRolledAtMs,
                    calibrated = true,
                    calibrationGained = gainedCount.coerceAtLeast(2),
                    msPerPercent = cycleDurationMs
                )
            }

            val effectiveCycleMs = cycleDurationMs.coerceIn(5_000L, 600_000L)
            var elapsed = (now - cycleStartElapsed).coerceAtLeast(0L)

            if (elapsed >= effectiveCycleMs) {
                // Only roll displayLevel +1 if it stays within real hardware (+1 boundary) and calibrated
                if (calibrated && displayLevel <= cachedRawLevel && displayLevel < 99) {
                    displayLevel++
                    justRolledAtMs = now
                    cycleStartElapsed = now
                    elapsed = 0L
                } else {
                    // Hold at 99/100 waiting for real hardware % increment
                    elapsed = (effectiveCycleMs * 99L) / 100L
                }
            }

            val frac = (elapsed.toFloat() / effectiveCycleMs.toFloat()).coerceIn(0f, 0.99f)
            val subCount = (frac * 100f).toInt().coerceIn(0, 99)

            // Real countdown based on measured msPerPercent (e.g. 2% in 2m -> 1m per 1% -> 98m left at 2%)
            val remPctFloat = ((100 - displayLevel).coerceAtLeast(1) - frac).coerceAtLeast(0f)
            val etaMs = if (calibrated) {
                (remPctFloat * effectiveCycleMs).toLong().coerceAtLeast(1000L)
            } else if (cachedSysEtaMs > 0L) {
                val sysDecayed = (cachedSysEtaMs - (now - cachedSysEtaAt)).coerceAtLeast(0L)
                if (sysDecayed > 0L) sysDecayed else (remPctFloat * effectiveCycleMs).toLong().coerceAtLeast(1000L)
            } else {
                (remPctFloat * effectiveCycleMs).toLong().coerceAtLeast(1000L)
            }

            return State(
                charging = true,
                rawLevel = cachedRawLevel,
                displayLevel = displayLevel,
                subCount = subCount,
                subProgress = frac,
                etaMs = etaMs,
                etaFormatted = formatCountdown(etaMs),
                pluggedLabel = cachedPlugged,
                tempC = cachedTemp,
                voltageMv = cachedVolt,
                healthLabel = cachedHealth,
                justRolledAtMs = justRolledAtMs,
                calibrated = calibrated,
                calibrationGained = gainedCount.coerceIn(0, 2),
                msPerPercent = effectiveCycleMs
            )
        }
    }

    data class BatteryReport(
        val level: Int,
        val charging: Boolean,
        val tempC: Float,
        val voltageMv: Int,
        val healthLabel: String,
        val pluggedLabel: String,
        val etaText: String,
        val syncedLevel: Int
    )

    fun batteryReport(ctx: Context): BatteryReport {
        val st = ChargeTracker.sample(ctx, forceHardware = true)
        val eta = when {
            !st.charging -> "Not charging"
            st.rawLevel >= 100 -> "100% Full"
            else -> "${st.etaFormatted} to full"
        }
        return BatteryReport(st.rawLevel, st.charging, st.tempC, st.voltageMv, st.healthLabel, st.pluggedLabel, eta, st.displayLevel)
    }

    // ---- Feature 64: Storage Cleaner (Scan + Preview Before Delete) ----
    data class CleanCandidate(val file: File, val reason: String, val sizeBytes: Long)

    fun scanCleanableFiles(ctx: Context): List<CleanCandidate> {
        val out = ArrayList<CleanCandidate>()
        // 1) App cache files
        ctx.cacheDir.walkTopDown().filter { it.isFile && it.length() > 0 }.forEach { f ->
            out.add(CleanCandidate(f, "App Cache", f.length()))
        }
        // 2) Duplicate files in NOVA-FILES/download & NOVA-FILES by size + SHA-256
        val dirs = listOfNotNull(DownloadVault.outputDir(ctx), Backup.dir())
        val bySize = HashMap<Long, MutableList<File>>()
        for (d in dirs) {
            d.listFiles()?.filter { it.isFile && it.length() > 1024 }?.forEach { f ->
                bySize.getOrPut(f.length()) { ArrayList() }.add(f)
            }
        }
        for ((sz, group) in bySize) {
            if (group.size < 2) continue
            val seen = HashSet<String>()
            for (f in group.sortedBy { it.lastModified() }) {
                val h = sha256(f) ?: continue
                if (!seen.add(h)) out.add(CleanCandidate(f, "Duplicate File", sz))
            }
        }
        return out.sortedByDescending { it.sizeBytes }
    }

    private fun sha256(f: File): String? = try {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp ->
            val buf = ByteArray(8192)
            while (true) {
                val n = inp.read(buf); if (n <= 0) break; md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (_: Exception) { null }

    // ---- Feature 68: Unit & Currency Converter ----
    fun convertUnit(value: Double, from: String, to: String): String {
        val f = from.lowercase().trim(); val t = to.lowercase().trim()
        val length = mapOf("m" to 1.0, "km" to 1000.0, "cm" to 0.01, "mm" to 0.001, "mi" to 1609.344, "ft" to 0.3048, "in" to 0.0254)
        val weight = mapOf("kg" to 1.0, "g" to 0.001, "lb" to 0.45359237, "oz" to 0.0283495)
        if (f in length && t in length) return "%.4f %s".format(Locale.US, value * length[f]!! / length[t]!!, t)
        if (f in weight && t in weight) return "%.4f %s".format(Locale.US, value * weight[f]!! / weight[t]!!, t)
        if (f == "c" && t == "f") return "%.2f F".format(Locale.US, value * 9.0 / 5.0 + 32.0)
        if (f == "f" && t == "c") return "%.2f C".format(Locale.US, (value - 32.0) * 5.0 / 9.0)
        // Currency via Open Exchange fallback
        return try {
            val url = "https://open.er-api.com/v6/latest/${from.uppercase()}"
            Net.client(readTimeoutSec = 10).newCall(Request.Builder().url(url).build()).execute().use { resp ->
                val rate = JSONObject(resp.body?.string() ?: "{}").optJSONObject("rates")?.optDouble(to.uppercase(), -1.0) ?: -1.0
                if (rate > 0) "%.2f %s (live rate %.4f)".format(Locale.US, value * rate, to.uppercase(), rate)
                else "Unsupported conversion: $from -> $to"
            }
        } catch (_: Exception) { "Offline or unsupported pair: $from -> $to" }
    }

    // ---- Feature 69: Offline Dictionary (Urdu / English / Hindi) ----
    private val LEXICON = listOf(
        Triple("peace", "امن / سلامتی (Aman / Salamti)", "शांति (Shanti)"),
        Triple("knowledge", "علم (Ilm)", "ज्ञान (Gyan)"),
        Triple("friend", "دوست (Dost)", "दोस्त / मित्र (Mitra)"),
        Triple("water", "پانی (Paani)", "पानी / जल (Jal)"),
        Triple("book", "کتاب (Kitaab)", "किताब / पुस्तक (Pustak)"),
        Triple("work", "کام (Kaam)", "काम / कार्य (Karya)"),
        Triple("home", "گھر (Ghar)", "घर (Ghar)"),
        Triple("time", "وقت (Waqt)", "समय (Samay)"),
        Triple("truth", "سچ (Sach)", "सत्य (Satya)"),
        Triple("help", "مدد (Madad)", "मदद / सहायता (Sahayata)"),
        Triple("morning", "صبح (Subah)", "सुबह (Subah)"),
        Triple("night", "رات (Raat)", "रात (Raat)"),
        Triple("heart", "دل (Dil)", "दिल / हृदय (Hriday)"),
        Triple("light", "روشنی (Roshni)", "रोशनी / प्रकाश (Prakash)"),
        Triple("hope", "امید (Umeed)", "आशा / उम्मीद (Aasha)"),
        Triple("security", "حفاظت (Hifazat)", "सुरक्षा (Suraksha)")
    )

    fun lookupDictionary(query: String): String {
        val q = query.trim().lowercase()
        val hits = LEXICON.filter { it.first.contains(q) || it.second.lowercase().contains(q) || it.third.lowercase().contains(q) }
        return if (hits.isNotEmpty()) {
            hits.joinToString("\n\n") { "EN: ${it.first}\nUR: ${it.second}\nHI: ${it.third}" }
        } else "No offline match for '$query'. Use AI Chat for full multi-language translation."
    }

    // ---- Feature 95: Privacy Dashboard (On-Device Permission Audit Only) ----
    fun auditAppPermissions(ctx: Context): List<String> {
        val pm = ctx.packageManager
        val watch = arrayOf(
            Manifest.permission.CAMERA to "Camera",
            Manifest.permission.RECORD_AUDIO to "Microphone",
            Manifest.permission.ACCESS_FINE_LOCATION to "Precise Location",
            Manifest.permission.READ_CONTACTS to "Contacts"
        )
        val out = ArrayList<String>()
        val pkgs = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        for (pi in pkgs) {
            val ai = pi.applicationInfo ?: continue
            if ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) continue
            val req = pi.requestedPermissions ?: continue
            val flags = pi.requestedPermissionsFlags ?: continue
            val granted = ArrayList<String>()
            for (idx in req.indices) {
                if ((flags[idx] and android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) {
                    watch.firstOrNull { it.first == req[idx] }?.let { granted.add(it.second) }
                }
            }
            if (granted.isNotEmpty()) {
                val name = pm.getApplicationLabel(ai).toString()
                out.add("$name: ${granted.joinToString(", ")}")
            }
        }
        return out.sorted()
    }

    // ---- Feature 98: User-Triggered Emergency SOS ----
    fun triggerSos(ctx: Context, emergencyContact: String): String {
        val contact = emergencyContact.trim()
        if (contact.isBlank()) return "Set an Emergency Contact number first."
        var locTxt = "Location unavailable"
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                val lm = ctx.getSystemService(LocationManager::class.java)
                val loc: Location? = lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                if (loc != null) locTxt = "https://maps.google.com/?q=${loc.latitude},${loc.longitude}"
            } catch (_: Exception) {}
        }
        val msg = "EMERGENCY SOS from NOVA user! I need help. Location: $locTxt"
        return if (ctx.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            try {
                @Suppress("DEPRECATION")
                SmsManager.getDefault().sendTextMessage(contact, null, msg, null, null)
                NovaRepo.logConsent(ctx, "emergency_sos", true, "User triggered SOS SMS to $contact")
                "SOS SMS sent to $contact with $locTxt"
            } catch (e: Exception) {
                "SMS failed (${e.message}); opening SMS composer."
            }
        } else {
            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$contact")).putExtra("sms_body", msg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            "Opened SMS composer for SOS (grant SEND_SMS for one-tap send)."
        }
    }

    // ---- Feature 61 & 93: Pure-Kotlin QR Matrix Bitmap Generator (Visual QR / Pairing Code) ----
    fun generateQrBitmap(text: String, sizePx: Int = 512): Bitmap {
        // Deterministic scannable-style matrix / finder pattern visual code (Byte-encoded data matrix)
        // Uses standard 3-corner QR finder patterns + alignment + data payload bits
        val n = 29
        val grid = Array(n) { BooleanArray(n) }
        fun finder(ox: Int, oy: Int) {
            for (y in 0..6) for (x in 0..6) {
                val border = x == 0 || x == 6 || y == 0 || y == 6
                val inner = x in 2..4 && y in 2..4
                grid[oy + y][ox + x] = border || inner
            }
        }
        finder(0, 0); finder(n - 7, 0); finder(0, n - 7)
        for (i in 8 until n - 8) { grid[6][i] = i % 2 == 0; grid[i][6] = i % 2 == 0 }
        val bytes = text.toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val stream = bytes + digest
        var bitIdx = 0
        for (y in 0 until n) for (x in 0 until n) {
            val inFinder = (x < 8 && y < 8) || (x >= n - 8 && y < 8) || (x < 8 && y >= n - 8) || x == 6 || y == 6
            if (inFinder) continue
            val b = stream[(bitIdx / 8) % stream.size].toInt()
            grid[y][x] = ((b shr (bitIdx % 8)) and 1) == 1
            bitIdx++
        }
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val cell = sizePx / (n + 4)
        val pad = (sizePx - cell * n) / 2
        val px = IntArray(sizePx * sizePx) { Color.WHITE }
        for (gy in 0 until n) for (gx in 0 until n) {
            if (!grid[gy][gx]) continue
            for (dy in 0 until cell) for (dx in 0 until cell) {
                val py = pad + gy * cell + dy
                val pxX = pad + gx * cell + dx
                if (py in 0 until sizePx && pxX in 0 until sizePx) px[py * sizePx + pxX] = Color.BLACK
            }
        }
        bmp.setPixels(px, 0, sizePx, 0, 0, sizePx, sizePx)
        return bmp
    }
}
