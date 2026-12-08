package com.nova.app

import android.content.Context
import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Agent 13 (GitHub & Web Actions Agent):
 *  - Push code projects to GitHub via Termux (git + gh) OR directly via GitHub REST API (if GitHub token saved)
 *  - Create & run GitHub Actions workflows (.github/workflows/nova_ci.yml) + inspect run logs
 *  - Open GitHub repo / Actions tab live in NOVA Browser
 */
object GitHubAgent {
    private const val API = "https://api.github.com"

    fun run(ctx: Context, a: JSONObject): String {
        val action = a.optString("action", "push").lowercase().trim()
        val repo = a.optString("repo_name").trim().ifEmpty { "nova-" + (System.currentTimeMillis() % 100000) }
        val localDir = a.optString("local_dir").trim().ifEmpty { CodeStudio.saveDir(ctx).absolutePath }
        val workflowCmd = a.optString("workflow_command").trim()
        val workflowName = a.optString("workflow_file").trim().ifEmpty { "nova_ci.yml" }

        return when (action) {
            "create_action", "add_workflow" -> {
                val wfFile = ensureWorkflowFile(File(localDir), workflowName, workflowCmd)
                val pushRes = pushProject(ctx, repo, localDir)
                "Workflow tayyar: ${wfFile.name}\n$pushRes"
            }
            "run_action", "trigger_action", "run_workflow" -> {
                ensureWorkflowFile(File(localDir), workflowName, workflowCmd)
                val pushRes = pushProject(ctx, repo, localDir)
                val trigRes = triggerWorkflow(ctx, repo, workflowName)
                "$pushRes\n$trigRes"
            }
            "status", "check_actions" -> checkWorkflowRuns(ctx, repo)
            "open_actions", "open_browser" -> openRepoInBrowser(ctx, repo)
            else -> pushProject(ctx, repo, localDir)
        }
    }

    fun executeInstruction(ctx: Context, instruction: String): String {
        val low = instruction.lowercase()
        val repoMatch = Regex("repo(?:sitory)?\\s*[:=]?\\s*([A-Za-z0-9._-]+(?:/[A-Za-z0-9._-]+)?)", RegexOption.IGNORE_CASE).find(instruction)
        val repo = repoMatch?.groupValues?.get(1) ?: "nova-project"
        val action = when {
            low.contains("status") || low.contains("check") -> "status"
            low.contains("action") || low.contains("workflow") || low.contains("run") -> "run_action"
            low.contains("browser") || low.contains("open") -> "open_actions"
            else -> "push"
        }
        return run(ctx, JSONObject().put("action", action).put("repo_name", repo))
    }

    fun ensureWorkflowFile(projectDir: File, fileName: String = "nova_ci.yml", customCmd: String = ""): File {
        val wfDir = File(projectDir, ".github/workflows").apply { mkdirs() }
        val wfFile = File(wfDir, if (fileName.endsWith(".yml") || fileName.endsWith(".yaml")) fileName else "$fileName.yml")
        val hasPkgJson = File(projectDir, "package.json").exists()
        val hasPy = projectDir.listFiles()?.any { it.extension.equals("py", true) } == true
        val hasGradle = File(projectDir, "build.gradle").exists() || File(projectDir, "build.gradle.kts").exists()

        val runBlock = when {
            customCmd.isNotBlank() -> customCmd
            hasGradle -> "chmod +x gradlew 2>/dev/null || true\n          ./gradlew assembleDebug || gradle assembleDebug"
            hasPkgJson -> "npm install && (npm test || node index.js || true)"
            hasPy -> "python3 -m py_compile *.py 2>/dev/null || true\n          for f in *.py; do [ -f \"${'$'}f\" ] && python3 \"${'$'}f\"; done"
            else -> "ls -la && echo 'NOVA GitHub Actions build OK'"
        }

        val yml = """
name: NOVA CI Runner
on:
  push:
    branches: [ main, master ]
  workflow_dispatch:

jobs:
  run-code:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-node@v4
        if: ${if (hasPkgJson) "true" else "false"}
        with:
          node-version: '20'
      - uses: actions/setup-python@v5
        if: ${if (hasPy) "true" else "false"}
        with:
          python-version: '3.11'
      - name: Run Project Code
        run: |
          $runBlock
        """.trimIndent() + "\n"
        wfFile.writeText(yml)
        return wfFile
    }

    fun pushProject(ctx: Context, repoName: String, localDir: String): String {
        val dir = File(localDir)
        if (!dir.exists()) return "FAIL: Folder nahi mila: $localDir"

        // 1. Try Termux git + gh first if Termux is installed
        if (TermuxBridge.installed(ctx)) {
            val out = DeployHub.githubPush(ctx, repoName.substringAfterLast('/'), dir.absolutePath)
            if (out.contains("https://github.com/")) return "OK (Termux -> GitHub): $out"
            val tok = Keys.githubToken(ctx)
            if (tok.isEmpty()) return out
        }

        // 2. Direct GitHub REST API push fallback when GitHub Token is saved (works even without Termux!)
        val tok = Keys.githubToken(ctx)
        if (tok.isEmpty()) {
            return "FAIL: Termux 'gh auth login' karein ya Agents Hub mein GitHub Token save karein."
        }
        return pushViaApi(tok, repoName, dir)
    }

    private fun pushViaApi(token: String, repoInput: String, dir: File): String {
        return try {
            val userReq = Request.Builder().url("$API/user")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .build()
            val uResp = Net.client(25).newCall(userReq).execute()
            val uBody = uResp.body?.string() ?: ""
            val uCode = uResp.code
            uResp.close()
            if (uCode !in 200..299) return "FAIL: GitHub Token invalid (HTTP $uCode)"
            val login = JSONObject(uBody).optString("login")
            val owner = if (repoInput.contains('/')) repoInput.substringBefore('/') else login
            val repo = repoInput.substringAfterLast('/')

            // Ensure repo exists
            val checkReq = Request.Builder().url("$API/repos/$owner/$repo")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .build()
            val cResp = Net.client(20).newCall(checkReq).execute()
            val cCode = cResp.code
            cResp.close()
            if (cCode == 404) {
                val createBody = JSONObject().put("name", repo).put("private", false).put("auto_init", false)
                val crReq = Request.Builder().url("$API/user/repos")
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/vnd.github+json")
                    .post(createBody.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                Net.client(25).newCall(crReq).execute().close()
            }

            var uploaded = 0
            val files = dir.walkTopDown()
                .filter { it.isFile && !it.absolutePath.contains("/.git/") && it.length() < 2_000_000L }
                .take(80)
                .toList()
            for (f in files) {
                val rel = f.relativeTo(dir).path.replace(File.separatorChar, '/')
                val existingSha = getFileSha(token, owner, repo, rel)
                val b64 = Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
                val putJson = JSONObject()
                    .put("message", "NOVA upload: $rel")
                    .put("content", b64)
                if (existingSha.isNotEmpty()) putJson.put("sha", existingSha)
                val pReq = Request.Builder().url("$API/repos/$owner/$repo/contents/$rel")
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/vnd.github+json")
                    .put(putJson.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                val pResp = Net.client(25).newCall(pReq).execute()
                if (pResp.isSuccessful) uploaded++
                pResp.close()
            }
            val url = "https://github.com/$owner/$repo"
            WallBus.pushFeed("GITHUB", "Uploaded $uploaded file(s) -> $repo")
            "OK: GitHub par $uploaded file(s) upload ho gayin: $url"
        } catch (e: Exception) {
            "FAIL: GitHub API upload error: ${e.message}"
        }
    }

    private fun getFileSha(token: String, owner: String, repo: String, relPath: String): String {
        return try {
            val req = Request.Builder().url("$API/repos/$owner/$repo/contents/$relPath")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .build()
            Net.client(15).newCall(req).execute().use { r ->
                if (r.isSuccessful) JSONObject(r.body?.string() ?: "{}").optString("sha", "") else ""
            }
        } catch (_: Throwable) { "" }
    }

    fun triggerWorkflow(ctx: Context, repoInput: String, workflowFile: String = "nova_ci.yml"): String {
        if (TermuxBridge.installed(ctx)) {
            val out = TermuxBridge.run(ctx, "gh workflow run \"$workflowFile\" -R \"$repoInput\" 2>&1 || gh workflow run \"$workflowFile\" 2>&1; sleep 2; gh run list -L 3 2>&1", false)
            if (!out.contains("not found", true) && !out.contains("permission nahi", true)) {
                WallBus.pushFeed("ACTIONS", "Triggered $workflowFile")
                return "GitHub Actions run output:\n$out"
            }
        }
        val tok = Keys.githubToken(ctx)
        if (tok.isEmpty()) return "INFO: Workflow pushed! Actions tab dekhne ke liye GitHub Token ya Termux 'gh' login karein."
        return try {
            val fullRepo = if (repoInput.contains('/')) repoInput else {
                val uResp = Net.client(15).newCall(
                    Request.Builder().url("$API/user").header("Authorization", "Bearer $tok").build()
                ).execute()
                val login = JSONObject(uResp.body?.string() ?: "{}").optString("login")
                uResp.close()
                "$login/$repoInput"
            }
            val body = JSONObject().put("ref", "main")
            val req = Request.Builder().url("$API/repos/$fullRepo/actions/workflows/$workflowFile/dispatches")
                .header("Authorization", "Bearer $tok")
                .header("Accept", "application/vnd.github+json")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            Net.client(20).newCall(req).execute().use { r ->
                if (r.code == 204 || r.isSuccessful) "OK: GitHub Actions workflow '$workflowFile' start ho gaya! https://github.com/$fullRepo/actions"
                else "GitHub Actions response (HTTP ${r.code}): ${r.body?.string()?.take(200)}"
            }
        } catch (e: Exception) {
            "FAIL: Workflow trigger error: ${e.message}"
        }
    }

    fun checkWorkflowRuns(ctx: Context, repoInput: String): String {
        if (TermuxBridge.installed(ctx)) {
            val out = TermuxBridge.run(ctx, "gh run list -L 5 2>&1", false)
            if (out.contains("exit=0")) return out
        }
        val tok = Keys.githubToken(ctx)
        if (tok.isEmpty()) return "GitHub Token ya Termux gh auth login chahiye."
        return try {
            val fullRepo = if (repoInput.contains('/')) repoInput else {
                val uResp = Net.client(15).newCall(Request.Builder().url("$API/user").header("Authorization", "Bearer $tok").build()).execute()
                val login = JSONObject(uResp.body?.string() ?: "{}").optString("login")
                uResp.close()
                "$login/$repoInput"
            }
            val req = Request.Builder().url("$API/repos/$fullRepo/actions/runs?per_page=5")
                .header("Authorization", "Bearer $tok")
                .header("Accept", "application/vnd.github+json")
                .build()
            Net.client(20).newCall(req).execute().use { r ->
                val arr = JSONObject(r.body?.string() ?: "{}").optJSONArray("workflow_runs") ?: JSONArray()
                if (arr.length() == 0) "Koi GitHub Actions run nahi mila ($fullRepo)."
                else buildString {
                    for (i in 0 until arr.length()) {
                        val run = arr.getJSONObject(i)
                        append("#${i + 1} ${run.optString("name")} — ${run.optString("status")} (${run.optString("conclusion")})\n")
                    }
                }
            }
        } catch (e: Exception) {
            "FAIL: ${e.message}"
        }
    }

    fun openRepoInBrowser(ctx: Context, repoInput: String): String {
        val url = if (repoInput.startsWith("http", true)) repoInput else "https://github.com/$repoInput"
        NovaBrowser.openVisible(ctx, url)
        return "OK: NOVA Browser mein GitHub khol diya: $url"
    }
}
