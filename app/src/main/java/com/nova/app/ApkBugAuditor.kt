package com.nova.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Agent 15 (NOVA APK Bug Scanner / Self-Auditor):
 *  - STRICT ISOLATION: ONLY inspects internal NOVA APK runtime, crash logs, failed tasks,
 *    permissions, memory error logs, API key health & browser/service state, and writes
 *    structured bug reports into /storage/emulated/0/NOVA-FILES/bug_reports/.
 *  - NEVER clicks UI, NEVER sends messages/calls, and performs NO other phone actions.
 */
object ApkBugAuditor {
    private val scanning = AtomicBoolean(false)
    @Volatile var lastScanAt = 0L

    fun reportDir(ctx: Context): File =
        Backup.sub("bug_reports") ?: File(ctx.filesDir, "bug_reports").apply { mkdirs() }

    fun latestReport(ctx: Context): File = File(reportDir(ctx), "LATEST_APK_BUG_REPORT.txt")

    fun isAutoEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getBoolean("apk_audit_auto", true)

    fun setAutoEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().putBoolean("apk_audit_auto", on).apply()
    }

    /** Lightweight background auto-audit (called safely on startup / guard cycle). */
    fun scheduleAutoAudit(ctx: Context) {
        if (!isAutoEnabled(ctx) || !NovaAgents.isEnabled(ctx, 15)) return
        val now = System.currentTimeMillis()
        if (now - lastScanAt < 25 * 60_000L) return
        Thread {
            try {
                Thread.sleep(12_000L)
                if (isAutoEnabled(ctx) && NovaAgents.isEnabled(ctx, 15)) {
                    scanAndWriteReport(ctx.applicationContext, "auto-background")
                }
            } catch (_: Throwable) {}
        }.apply { isDaemon = true; start() }
    }

    /** Scans ONLY internal NOVA APK diagnostics and writes a clean report into NOVA-FILES/bug_reports/. */
    fun scanAndWriteReport(ctx: Context, trigger: String = "manual"): String {
        if (!NovaAgents.isEnabled(ctx, 15)) return "OFF: Agent 15 (APK Bug Scanner) abhi OFF hai."
        if (!scanning.compareAndSet(false, true)) return "INFO: Agent 15 pehle se bug scan kar raha hai."
        NovaAgents.startWork(15, "APK audit ($trigger)")
        return try {
            lastScanAt = System.currentTimeMillis()
            val issues = ArrayList<String>()
            val warnings = ArrayList<String>()
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

            // 1. Crash log check
            val crashFiles = listOfNotNull(
                File(ctx.filesDir, "crash.log"),
                Backup.file("crash.log")
            ).distinctBy { it.absolutePath }
            var crashLinesCount = 0
            val recentCrashes = ArrayList<String>()
            for (cf in crashFiles) {
                if (cf.exists() && cf.length() > 0) {
                    val lines = try { cf.readLines() } catch (_: Throwable) { emptyList() }
                    crashLinesCount += lines.size
                    recentCrashes.addAll(lines.takeLast(12))
                }
            }
            if (crashLinesCount > 0) {
                issues.add("CRASH_LOG: $crashLinesCount crash trace line(s) detected in NOVA crash.log")
            }

            // 2. Memory log errors / failures check
            val memLog = File(ctx.filesDir, "memory_log.txt")
            val errorLines = ArrayList<String>()
            if (memLog.exists()) {
                try {
                    memLog.readLines().takeLast(250).forEach { line ->
                        if (line.contains("FAIL:", true) || line.contains("crash", true) ||
                            line.contains("Exception", true) || line.contains("error:", true)
                        ) {
                            errorLines.add(line.take(180))
                        }
                    }
                } catch (_: Throwable) {}
            }
            if (errorLines.isNotEmpty()) {
                issues.add("RUNTIME_ERRORS: ${errorLines.size} recent FAIL/Exception entries in NOVA memory_log")
            }

            // 3. Failed scheduled tasks check
            val failed = try { FailedTasks.all(ctx) } catch (_: Throwable) { emptyList() }
            if (failed.isNotEmpty()) {
                warnings.add("FAILED_TASKS: ${failed.size} scheduled task(s) failed recently")
            }

            // 4. Permissions & services health check
            fun perm(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
            if (!perm(Manifest.permission.RECORD_AUDIO)) issues.add("PERM_MISSING: RECORD_AUDIO not granted (voice/mic blocked)")
            if (!SetupActivity.accessibilityOn(ctx)) issues.add("SERVICE_OFF: NOVA AccessibilityService is OFF (UI automation blocked)")
            if (!Settings.canDrawOverlays(ctx)) warnings.add("PERM_WARN: Overlay (Display over other apps) OFF")
            if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
                warnings.add("PERM_WARN: All Files Access (MANAGE_EXTERNAL_STORAGE) OFF — NOVA-FILES external write limited")
            }
            if (!CallAssistant.isNotificationListenerEnabled(ctx)) {
                warnings.add("SERVICE_WARN: WhatsApp Call Notification Listener OFF")
            }

            // 5. API Key & storage health
            if (Keys.all(ctx).isEmpty()) issues.add("CONFIG_ERR: Gemini API Key empty — live AI & agents cannot connect")
            if (ctx.filesDir.freeSpace < 150L * 1024L * 1024L) {
                warnings.add("STORAGE_LOW: Free internal space below 150 MB")
            }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val reportText = buildString {
                append("====================================================\n")
                append("NOVA APK BUG & HEALTH REPORT (Agent 15 Auto-Auditor)\n")
                append("Generated: ${fmt.format(Date())} | Trigger: $trigger\n")
                append("App: ${ctx.packageName} | Android SDK: ${Build.VERSION.SDK_INT}\n")
                append("====================================================\n\n")
                append("SUMMARY: ${issues.size} critical/error issue(s), ${warnings.size} warning(s)\n\n")

                append("[1] CRITICAL / BUG FINDINGS:\n")
                if (issues.isEmpty()) append("  - None found (clean)\n")
                else issues.forEach { append("  * $it\n") }

                append("\n[2] WARNINGS / CONFIG CHECKS:\n")
                if (warnings.isEmpty()) append("  - None\n")
                else warnings.forEach { append("  * $it\n") }

                append("\n[3] RECENT RUNTIME ERRORS (Last ${errorLines.takeLast(12).size}):\n")
                if (errorLines.isEmpty()) append("  - None recorded\n")
                else errorLines.takeLast(12).forEach { append("  > $it\n") }

                append("\n[4] RECENT CRASH TRACES (Last ${recentCrashes.size}):\n")
                if (recentCrashes.isEmpty()) append("  - No crash stack traces\n")
                else recentCrashes.forEach { append("  ! $it\n") }

                append("\n[5] FAILED TASKS:\n")
                if (failed.isEmpty()) append("  - No failed tasks\n")
                else failed.takeLast(8).forEach { append("  - ${it.optString("text")} | ${it.optString("reason")}\n") }
            }

            val dir = reportDir(ctx)
            val tsFile = File(dir, "nova_bugs_$stamp.txt")
            val latest = latestReport(ctx)
            tsFile.writeText(reportText)
            latest.writeText(reportText)
            WallBus.fileEvent(tsFile.name, tsFile.length(), true)

            val summary = "OK (Agent 15): ${issues.size} bug/error(s), ${warnings.size} warning(s) found. Report saved in NOVA-FILES/bug_reports/${tsFile.name}"
            NovaAgents.finishWork(15, summary)
            summary
        } catch (e: Exception) {
            val err = "FAIL (Agent 15): ${e.message}"
            NovaAgents.finishWork(15, err)
            err
        } finally {
            scanning.set(false)
        }
    }
}
