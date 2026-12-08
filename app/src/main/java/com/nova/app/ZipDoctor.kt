package com.nova.app

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Agent 3 (Files: zip/extract/create/read/edit/rename)
 * + Agent 12 (Zip Fixer: scans up to 500+ files inside a downloaded zip, finds & fixes errors via Gemini,
 *   replaces old author/brand names & phone numbers with owner's name/number, renames files, and creates
 *   a brand-new renamed zip right inside the original Download/source folder).
 */
object ZipDoctor {
    private val TEXT_EXTS = setOf(
        "txt", "md", "json", "xml", "html", "htm", "css", "scss", "js", "jsx", "ts", "tsx",
        "py", "kt", "kts", "java", "c", "cpp", "h", "hpp", "sh", "bash", "yaml", "yml",
        "toml", "ini", "cfg", "conf", "env", "properties", "gradle", "sql", "php", "rb", "go", "rs", "csv"
    )

    private fun isTextFile(f: File): Boolean {
        val ext = f.extension.lowercase()
        if (ext in TEXT_EXTS) return true
        if (f.name.lowercase() in setOf("readme", "license", "dockerfile", "makefile", ".env", ".gitignore")) return true
        return false
    }

    fun findZip(ctx: Context, query: String): File? {
        val q = query.trim()
        if (q.isNotEmpty()) {
            val direct = File(q)
            if (direct.isAbsolute && direct.isFile) return direct
        }
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val sd = Environment.getExternalStorageDirectory()
        val roots = listOfNotNull(
            dl,
            File(dl, "NOVA-Backups"),
            File(sd, "NOVA-FILES/download"),
            File(sd, "NOVA-FILES/backups"),
            File(sd, "NOVA-FILES"),
            try { DownloadVault.outputDir(ctx) } catch (_: Throwable) { null },
            try { CodeStudio.saveDir(ctx) } catch (_: Throwable) { null }
        ).distinctBy { it.absolutePath }

        val zips = ArrayList<File>()
        for (r in roots) {
            if (!r.exists() || !r.isDirectory) continue
            r.listFiles()?.forEach { f ->
                if (f.isFile && f.extension.equals("zip", true)) zips.add(f)
            }
        }
        if (zips.isEmpty()) return null
        if (q.isEmpty()) return zips.maxByOrNull { it.lastModified() }
        val low = q.lowercase().removeSuffix(".zip")
        return zips.filter { it.name.lowercase().contains(low) }.maxByOrNull { it.lastModified() }
            ?: zips.maxByOrNull { it.lastModified() }
    }

    fun safeUnzip(zipFile: File, destDir: File): Int {
        if (!destDir.exists()) destDir.mkdirs()
        val canonDest = destDir.canonicalPath + File.separator
        var count = 0
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                val canonOut = outFile.canonicalPath
                if (!canonOut.startsWith(canonDest) && canonOut != destDir.canonicalPath) {
                    throw SecurityException("Blocked unsafe zip entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(outFile)).use { bos ->
                        zis.copyTo(bos, 8192)
                    }
                    count++
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return count
    }

    fun zipDir(srcDir: File, outZip: File): Int {
        outZip.parentFile?.mkdirs()
        var count = 0
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outZip))).use { zos ->
            srcDir.walkTopDown().forEach { f ->
                if (f.isFile) {
                    val rel = f.relativeTo(srcDir).path.replace(File.separatorChar, '/')
                    zos.putNextEntry(ZipEntry(rel))
                    FileInputStream(f).use { fis -> fis.copyTo(zos, 8192) }
                    zos.closeEntry()
                    count++
                }
            }
        }
        return count
    }

    /** Detects likely existing author/brand names and phone numbers inside a project folder. */
    private fun detectOldIdentity(files: List<File>, newName: String, newNumber: String): Pair<List<String>, List<String>> {
        val foundNames = LinkedHashSet<String>()
        val foundNumbers = LinkedHashSet<String>()
        val authorRegex = Regex("(?im)(?:author|owner|developer|created\\s*by|made\\s*by|copyright\\s*(?:\\(c\\)|©)?\\s*(?:\\d{4})?|@author)\\s*[:\\-]?\\s*([A-Za-z][A-Za-z0-9 _.-]{2,28})")
        val phoneRegex = Regex("(?:\\+|00)?(?:92|1|44|91|971|966|0)?[\\s\\-]?3\\d{2}[\\s\\-]?\\d{7}|\\+\\d{9,14}")
        val newDigits = newNumber.filter { it.isDigit() }

        for (f in files.take(160)) {
            if (!isTextFile(f) || f.length() > 200_000L) continue
            val txt = try { f.readText() } catch (_: Throwable) { continue }
            authorRegex.findAll(txt).forEach { m ->
                val cand = m.groupValues[1].trim().trimEnd('.', ',', ';', '"', '\'')
                if (cand.length in 3..26 && !cand.equals(newName, true) &&
                    !cand.equals("MIT", true) && !cand.equals("Apache", true) && !cand.contains("http", true)
                ) {
                    foundNames.add(cand)
                }
            }
            phoneRegex.findAll(txt).forEach { m ->
                val raw = m.value.trim()
                val d = raw.filter { it.isDigit() }
                if (d.length in 9..15 && d != newDigits && !d.endsWith(newDigits.takeLast(8))) {
                    foundNumbers.add(raw)
                }
            }
        }
        return foundNames.take(5) to foundNumbers.take(5)
    }

    private fun quickSyntaxCheck(f: File, text: String): String? {
        val ext = f.extension.lowercase()
        if (ext == "json") {
            return try {
                JSONTokener(text).nextValue()
                null
            } catch (e: Exception) {
                "Invalid JSON: ${e.message?.take(80)}"
            }
        }
        if (ext in setOf("js", "jsx", "ts", "tsx", "kt", "java", "c", "cpp", "css")) {
            var braces = 0
            var parens = 0
            var inStr: Char? = null
            var esc = false
            for (ch in text) {
                if (esc) { esc = false; continue }
                if (inStr != null) {
                    if (ch == '\\') esc = true else if (ch == inStr) inStr = null
                    continue
                }
                if (ch == '"' || ch == '\'' || ch == '`') inStr = ch
                else if (ch == '{') braces++
                else if (ch == '}') braces--
                else if (ch == '(') parens++
                else if (ch == ')') parens--
            }
            if (braces != 0 || parens != 0) {
                return "Unbalanced brackets (braces=$braces, parens=$parens)"
            }
        }
        if (ext == "html" || ext == "htm") {
            if (!text.contains("<html", true) && text.contains("<body", true)) {
                return "Missing <html> wrapper"
            }
        }
        if (text.contains("SYNTAX_ERROR", true) || text.contains("FIXME", true) || text.contains("BROKEN", true)) {
            return "Contains error/FIXME marker"
        }
        return null
    }

    private fun aiFixFile(ctx: Context, relPath: String, content: String, errorHint: String, ownerName: String, ownerNumber: String): String? {
        val apiKey = Keys.forAgent(ctx, 12)
        if (apiKey.isEmpty() || !Net.online(ctx)) return null
        val prompt = "Fix all syntax/logic/runtime bugs in this file '$relPath' ($errorHint). " +
            "Also ensure author/owner references match '$ownerName' and phone contact '$ownerNumber'. " +
            "Return ONLY the complete corrected file content inside a single fenced code block (```...```), no extra commentary.\n\n" +
            content.take(14_000)
        val body = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))
        )
        val res = GeminiRest.post(ctx, body, overrideKey = apiKey)
        if (!res.ok) return null
        val txt = try {
            val arr = JSONObject(res.text).optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")
            buildString {
                if (arr != null) for (i in 0 until arr.length()) append(arr.optJSONObject(i)?.optString("text", "") ?: "")
            }
        } catch (_: Throwable) { "" }
        val block = Regex("```[a-zA-Z0-9_-]*\\s*\\n(.*?)```", RegexOption.DOT_MATCHES_ALL).find(txt)?.groupValues?.get(1)?.trimEnd()
        return block?.takeIf { it.isNotBlank() }
    }

    /** Agent 12 main execution: scan up to 500+ files inside zip, fix bugs, replace old name/number, rename & create new zip in same Download/source folder. */
    fun process(ctx: Context, a: JSONObject): String {
        val zipQuery = a.optString("zip_query").trim()
        val instruction = a.optString("instruction").trim()
        val prefs = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)
        val newName = a.optString("new_name").trim().ifEmpty { Personas.userName(ctx) }
        val newNumber = a.optString("new_number").trim().ifEmpty {
            (prefs.getString("user_contact", "") ?: "").ifBlank { "923141613159" }
        }
        val fixErrors = a.optBoolean("fix_code_errors", true)

        val srcZip = findZip(ctx, zipQuery)
            ?: return "FAIL: '${zipQuery.ifEmpty { ".zip" }}' file Downloads ya NOVA-FILES mein nahi mili."
        val sourceDir = srcZip.parentFile ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val workDir = File(ctx.cacheDir, "zipfix_${System.currentTimeMillis()}").apply { mkdirs() }

        return try {
            val extractedCount = safeUnzip(srcZip, workDir)
            if (extractedCount == 0) return "FAIL: Zip khali hai (${srcZip.name})."

            val allFiles = workDir.walkTopDown().filter { it.isFile }.toList()
            val (detectedNames, detectedNumbers) = detectOldIdentity(allFiles, newName, newNumber)

            val explicitOldName = a.optString("old_name").trim()
            val explicitOldNum = a.optString("old_number").trim()
            val oldNames = (listOf(explicitOldName) + detectedNames).filter { it.length >= 2 && !it.equals(newName, true) }.distinct()
            val oldNumbers = (listOf(explicitOldNum) + detectedNumbers).filter { it.filter { c -> c.isDigit() }.length >= 7 }.distinct()

            var readCount = 0
            var editedIdentity = 0
            var fixedErrors = 0
            var renamedFiles = 0
            val changeLog = ArrayList<String>()

            // Scan & edit EVERY file inside the zip (handles 100+ files cleanly)
            for (f in allFiles) {
                if (!isTextFile(f) || f.length() > 1_000_000L) continue
                readCount++
                var text = try { f.readText() } catch (_: Throwable) { continue }
                val orig = text

                for (on in oldNames) {
                    if (text.contains(on, ignoreCase = true)) {
                        text = text.replace(Regex(Regex.escape(on), RegexOption.IGNORE_CASE), newName)
                    }
                }
                for (onum in oldNumbers) {
                    if (text.contains(onum)) {
                        text = text.replace(onum, newNumber)
                    }
                    val digitsOnly = onum.filter { it.isDigit() }
                    if (digitsOnly.length >= 9 && text.contains(digitsOnly)) {
                        text = text.replace(digitsOnly, newNumber.filter { it.isDigit() })
                    }
                }
                if (text != orig) {
                    editedIdentity++
                    changeLog.add("IDENTITY: ${f.relativeTo(workDir).path}")
                }

                // Check errors & run Gemini AI repair (up to 15 flagged files per run to avoid timeouts)
                if (fixErrors && fixedErrors < 15) {
                    val err = quickSyntaxCheck(f, text)
                    val wantAiByInstr = instruction.isNotEmpty() && f.name.contains(instruction.take(18), true)
                    if (err != null || wantAiByInstr) {
                        val fixed = aiFixFile(ctx, f.relativeTo(workDir).path, text, err ?: instruction, newName, newNumber)
                        if (fixed != null && fixed != text) {
                            text = fixed
                            fixedErrors++
                            changeLog.add("FIXED (${err ?: "AI"}): ${f.relativeTo(workDir).path}")
                        }
                    }
                }

                if (text != orig) {
                    f.writeText(text)
                }
            }

            // Rename files whose filenames contain old author name
            if (oldNames.isNotEmpty()) {
                val cleanNew = newName.replace(Regex("[^A-Za-z0-9_-]"), "_")
                for (f in workDir.walkBottomUp().toList()) {
                    if (f == workDir) continue
                    var n = f.name
                    var changed = false
                    for (on in oldNames) {
                        if (n.contains(on, true)) {
                            n = n.replace(Regex(Regex.escape(on), RegexOption.IGNORE_CASE), cleanNew)
                            changed = true
                        }
                    }
                    if (changed && n != f.name) {
                        val target = File(f.parentFile, n)
                        if (!target.exists() && f.renameTo(target)) {
                            renamedFiles++
                            changeLog.add("RENAMED -> $n")
                        }
                    }
                }
            }

            val base = srcZip.nameWithoutExtension.replace(Regex("_fixed.*$"), "")
            val safeOwner = newName.replace(Regex("[^A-Za-z0-9_-]"), "").ifEmpty { "ISHAQ" }
            val customOut = a.optString("new_zip_name").trim()
            val outName = if (customOut.isNotEmpty()) {
                if (customOut.endsWith(".zip", true)) customOut else "$customOut.zip"
            } else {
                "${base}_fixed_${safeOwner}.zip"
            }
            var outZip = File(sourceDir, outName)
            if (outZip.canonicalPath == srcZip.canonicalPath) {
                outZip = File(sourceDir, "${base}_fixed_${safeOwner}_${System.currentTimeMillis() % 10000}.zip")
            }

            val packed = zipDir(workDir, outZip)
            try { MediaScannerConnection.scanFile(ctx, arrayOf(outZip.absolutePath), null, null) } catch (_: Throwable) {}
            WallBus.fileEvent(outZip.name, outZip.length(), true)

            // Save detailed report in NOVA-FILES/zip_fixes
            val repDir = Backup.sub("zip_fixes") ?: File(ctx.filesDir, "zip_fixes").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val repFile = File(repDir, "zip_fix_$stamp.txt")
            val summary = buildString {
                append("Source Zip: ${srcZip.absolutePath}\n")
                append("New Zip: ${outZip.absolutePath} (${outZip.length() / 1024} KB)\n")
                append("Files Extracted: $extractedCount | Text Read: $readCount | Identity Edited: $editedIdentity | Bugs Fixed: $fixedErrors | Files Renamed: $renamedFiles | Re-zipped: $packed\n")
                append("Applied Identity: Name='$newName', Number='$newNumber'\n")
                if (oldNames.isNotEmpty()) append("Replaced Names: ${oldNames.joinToString(", ")}\n")
                if (oldNumbers.isNotEmpty()) append("Replaced Numbers: ${oldNumbers.joinToString(", ")}\n")
                if (changeLog.isNotEmpty()) append("\nChanges:\n" + changeLog.take(60).joinToString("\n"))
            }
            try { repFile.writeText(summary) } catch (_: Throwable) {}

            "OK: Nayi zip tayyar hai!\nLocation: ${outZip.absolutePath}\nOriginal '${srcZip.name}' ($extractedCount files) mein $readCount files read huin, $editedIdentity mein naam/number ($newName / $newNumber) update hua, $fixedErrors errors fix hue, $renamedFiles rename hue."
        } catch (e: Exception) {
            "FAIL: Zip process error: ${e.message}"
        } finally {
            try { workDir.deleteRecursively() } catch (_: Throwable) {}
        }
    }

    /** Agent 3 (Files): create, read, edit, rename, zip, unzip files cleanly in NOVA-FILES / Download. */
    fun fileManage(ctx: Context, a: JSONObject): String {
        val action = a.optString("action").lowercase().trim()
        val path = a.optString("path").trim()
        val baseDir = Backup.dir() ?: ctx.filesDir
        fun resolveTarget(p: String): File {
            if (p.isEmpty()) return baseDir
            val f = File(p)
            return if (f.isAbsolute) f else NFiles.resolve(ctx, p) ?: File(baseDir, p)
        }
        return when (action) {
            "create", "write" -> {
                if (path.isEmpty()) return "FAIL: file path/name dein"
                val f = resolveTarget(path)
                f.parentFile?.mkdirs()
                f.writeText(a.optString("content"))
                WallBus.fileEvent(f.name, f.length(), true)
                "OK: File save ho gayi: ${f.absolutePath}"
            }
            "read" -> {
                val f = resolveTarget(path)
                if (!f.exists()) "FAIL: File nahi mili: ${f.absolutePath}"
                else if (f.isDirectory) f.listFiles()?.joinToString("\n") { "${if (it.isDirectory) "[DIR] " else ""}${it.name}" }.orEmpty()
                else f.readText().take(8000)
            }
            "rename" -> {
                val f = resolveTarget(path)
                val newName = a.optString("new_name").trim()
                if (!f.exists() || newName.isEmpty()) return "FAIL: File ya new_name missing hai"
                val dst = File(f.parentFile, newName)
                if (f.renameTo(dst)) "OK: Rename ho gayi -> ${dst.absolutePath}" else "FAIL: Rename nahi ho saki"
            }
            "unzip", "extract" -> {
                val src = findZip(ctx, path) ?: return "FAIL: Zip file nahi mili: $path"
                val dst = File(src.parentFile, src.nameWithoutExtension)
                val n = safeUnzip(src, dst)
                "OK: $n files extract ho gayin: ${dst.absolutePath}"
            }
            "zip" -> {
                val src = resolveTarget(path)
                if (!src.exists()) return "FAIL: Folder/file nahi mila: $path"
                val outName = a.optString("new_name").trim().ifEmpty { "${src.nameWithoutExtension}.zip" }
                val outZip = File(src.parentFile ?: baseDir, if (outName.endsWith(".zip", true)) outName else "$outName.zip")
                val n = if (src.isDirectory) zipDir(src, outZip) else {
                    val tmp = File(ctx.cacheDir, "z_${System.currentTimeMillis()}").apply { mkdirs() }
                    src.copyTo(File(tmp, src.name), overwrite = true)
                    val c = zipDir(tmp, outZip); tmp.deleteRecursively(); c
                }
                WallBus.fileEvent(outZip.name, outZip.length(), true)
                "OK: $n file(s) zip ban gayi: ${outZip.absolutePath}"
            }
            else -> "FAIL: action 'create', 'read', 'rename', 'unzip', ya 'zip' dein."
        }
    }
}
