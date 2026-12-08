package com.nova.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Multi-Agent Coordinator (17 Specialized Agents):
 *  - Agent 1  (Main)         : Command receive karega aur distribution
 *  - Agent 2  (Code)         : Code generate karega
 *  - Agent 3  (Files)        : Zip/extract aur file creation
 *  - Agent 4  (Browser)      : YouTube play, search aur navigation
 *  - Agent 5  (Status)       : Status sets (WhatsApp status / DP)
 *  - Agent 6  (Media)        : Gallery aur Downloads handle karega
 *  - Agent 7  (Memory)       : Remember aur Recall (+ Clipboard / Contacts)
 *  - Agent 8  (Gemini)       : Ask Gemini (+ Vision) handle karega
 *  - Agent 9  (Clock)        : Alarms, Timers, Reminders aur Namaz set karega
 *  - Agent 10 (Settings/Maps): Settings, Maps Navigation, Lock & Volume
 *  - Agent 11 (WhatsApp)     : Calls, Chat Translation, Voice Notes & WhatsApp Web
 *  - Agent 12 (Zip Fixer)    : 100+ files zip error find/fix, name/number replace, rename & re-zip
 *  - Agent 13 (GitHub/Web)   : GitHub upload (Termux/API) & GitHub Actions code run
 *  - Agent 14 (Deploy Ops)   : Hosting & deployments (Vercel/Netlify/Render/Host)
 *  - Agent 15 (APK Auditor)  : NOVA APK error/bug scanner -> ONLY writes reports in NOVA-FILES
 *  - Agent 16 (Trading)      : Chart/candles technical analysis & UP/DOWN/WAIT estimation
 *  - Agent 17 (Termux Only)  : ONLY runs Termux commands & returns exact stdout/stderr output
 */
object NovaAgents {
    enum class Status { FREE, WORKING, OFF }

    data class AgentSpec(
        val id: Int,
        val code: String,
        val shortName: String,
        val title: String,
        val role: String,
        val handles: String
    )

    data class RuntimeInfo(
        val id: Int,
        val status: Status,
        val currentTask: String = "",
        val lastResult: String = "",
        val updatedAt: Long = 0L,
        val runCount: Int = 0
    )

    val ALL: List<AgentSpec> = listOf(
        AgentSpec(1, "main", "MAIN", "Agent 1 (Main)", "Command receive & smart distribution", "Routes requests across all 15 specialist agents"),
        AgentSpec(2, "code", "CODE", "Agent 2 (Code)", "Code generation & repair", "DeepSeek, Claude & Gemini code generation"),
        AgentSpec(3, "files", "FILES", "Agent 3 (Files)", "Zip / extract & file creation", "Create, read, edit, zip & extract files"),
        AgentSpec(4, "browser", "BROWSER", "Agent 4 (Browser)", "YouTube play, search & web", "YouTube playback, Google search, web navigation"),
        AgentSpec(5, "status", "STATUS", "Agent 5 (Status)", "WhatsApp Status & DP", "Posts gallery photo/video status updates"),
        AgentSpec(6, "media", "MEDIA", "Agent 6 (Media)", "Gallery, Music & Downloads", "Gallery media, downloads vault, local music"),
        AgentSpec(7, "memory", "MEMORY", "Agent 7 (Memory)", "Remember, Recall & Contacts", "Long-term notes, clipboard & NOVA contacts"),
        AgentSpec(8, "gemini", "GEMINI", "Agent 8 (Gemini)", "Ask Gemini & Vision", "Gemini app queries, screen & photo inspection"),
        AgentSpec(9, "clock", "CLOCK", "Agent 9 (Clock)", "Alarms, Timers & Schedule", "Alarms, countdown timers, reminders & Azan"),
        AgentSpec(10, "settings_maps", "SET/MAP", "Agent 10 (Settings/Maps)", "Settings & Navigation", "Phone settings, Google Maps, lock & volume"),
        AgentSpec(11, "whatsapp", "WHATSAP", "Agent 11 (WhatsApp)", "Translation, Voice & WA Web", "WhatsApp calls, voice, translate & web.whatsapp.com"),
        AgentSpec(12, "zip_doctor", "ZIP-FIX", "Agent 12 (Zip Fixer)", "100+ file Zip fix & rename", "Finds errors, replaces author name/number, re-zips in Downloads"),
        AgentSpec(13, "github_web", "GITHUB", "Agent 13 (GitHub Actions)", "GitHub push & CI workflows", "Termux/API GitHub upload & GitHub Actions runner"),
        AgentSpec(14, "deploy_ops", "DEPLOY", "Agent 14 (Deploy Ops)", "Hosting & cloud deploys", "Vercel, Netlify, Render & web deployments"),
        AgentSpec(15, "apk_auditor", "BUG-RPT", "Agent 15 (APK Bug Scanner)", "Auto APK bug report -> NOVA-FILES", "ONLY finds NOVA errors/bugs & writes reports in NOVA-FILES"),
        AgentSpec(16, "trading", "TRADING", "Agent 16 (Trading Analyst)", "Chart analysis & forecast", "Candles/chart technical analysis & UP/DOWN/WAIT signal"),
        AgentSpec(17, "termux_cmd", "TERMUX", "Agent 17 (Termux Only)", "ONLY Termux command & output", "Strictly runs Termux commands and returns exact output")
    )

    private val activeTasks = ConcurrentHashMap<Int, String>()
    private val activeDepth = ConcurrentHashMap<Int, AtomicInteger>()
    private val lastResults = ConcurrentHashMap<Int, String>()
    private val updatedMap = ConcurrentHashMap<Int, Long>()
    private val counts = ConcurrentHashMap<Int, AtomicInteger>()

    fun byId(id: Int): AgentSpec = ALL.firstOrNull { it.id == id } ?: ALL.first()

    fun find(query: String): AgentSpec? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        q.toIntOrNull()?.let { n -> ALL.firstOrNull { it.id == n }?.let { return it } }
        return ALL.firstOrNull {
            it.code.equals(q, true) ||
                it.shortName.equals(q, true) ||
                it.title.lowercase().contains(q) ||
                it.role.lowercase().contains(q)
        } ?: when {
            q.contains("youtube") || q.contains("web") && !q.contains("whatsapp") && !q.contains("github") -> byId(4)
            q.contains("whatsapp") || q.contains("wa") -> byId(11)
            q.contains("zip") || q.contains("extract") -> byId(12)
            q.contains("github") || q.contains("action") || q.contains("workflow") -> byId(13)
            q.contains("termux") || q.contains("shell") || q.contains("bash") || q.contains("tmux") -> byId(17)
            q.contains("deploy") || q.contains("vercel") || q.contains("netlify") || q.contains("render") || q.contains("host") -> byId(14)
            q.contains("bug") || q.contains("apk") || q.contains("audit") -> byId(15)
            q.contains("trad") || q.contains("candle") || q.contains("chart") || q.contains("btc") -> byId(16)
            q.contains("code") -> byId(2)
            q.contains("file") -> byId(3)
            q.contains("status") -> byId(5)
            q.contains("media") || q.contains("download") || q.contains("music") -> byId(6)
            q.contains("mem") || q.contains("contact") || q.contains("clip") -> byId(7)
            q.contains("gemini") -> byId(8)
            q.contains("clock") || q.contains("alarm") || q.contains("timer") -> byId(9)
            q.contains("map") || q.contains("setting") || q.contains("lock") -> byId(10)
            else -> null
        }
    }

    fun isEnabled(ctx: Context, id: Int): Boolean =
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getBoolean("agent_enabled_$id", true)

    fun setEnabled(ctx: Context, id: Int, enabled: Boolean) {
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().putBoolean("agent_enabled_$id", enabled).apply()
        val sp = byId(id)
        WallBus.pushFeed("AGENT", "#$id ${sp.shortName} -> ${if (enabled) "FREE" else "OFF"}")
    }

    fun snapshot(ctx: Context): List<RuntimeInfo> {
        return ALL.map { sp ->
            val en = isEnabled(ctx, sp.id)
            val depth = activeDepth[sp.id]?.get() ?: 0
            val status = when {
                !en -> Status.OFF
                depth > 0 -> Status.WORKING
                else -> Status.FREE
            }
            RuntimeInfo(
                id = sp.id,
                status = status,
                currentTask = activeTasks[sp.id] ?: "",
                lastResult = lastResults[sp.id] ?: "",
                updatedAt = updatedMap[sp.id] ?: 0L,
                runCount = counts[sp.id]?.get() ?: 0
            )
        }
    }

    fun startWork(id: Int, taskLabel: String) {
        val sp = byId(id)
        activeDepth.computeIfAbsent(id) { AtomicInteger(0) }.incrementAndGet()
        activeTasks[id] = taskLabel.take(64)
        updatedMap[id] = System.currentTimeMillis()
        counts.computeIfAbsent(id) { AtomicInteger(0) }.incrementAndGet()
        WallBus.pushFeed("AG#${sp.id}", "${sp.shortName}: ${taskLabel.take(48)}")
    }

    fun finishWork(id: Int, resultSummary: String) {
        val rem = activeDepth.computeIfAbsent(id) { AtomicInteger(0) }.decrementAndGet()
        if (rem <= 0) {
            activeDepth[id]?.set(0)
            activeTasks[id] = ""
        }
        lastResults[id] = resultSummary.replace('\n', ' ').trim().take(120)
        updatedMap[id] = System.currentTimeMillis()
    }

    /** Maps any Tools.execute tool call directly to its responsible specialist agent (1..16). */
    fun agentForTool(toolName: String): Int = when (toolName) {
        "delegate_to_agent", "agent_status", "agent_toggle" -> 1
        "code_task" -> 2
        "file_manage" -> 3
        "youtube_play", "youtube_search", "web_search", "open_url", "open_in_chrome",
        "browser_open", "browser_read", "browser_click", "browser_type", "browser_scroll",
        "browser_nav", "browser_tabs", "browser_window", "browser_look", "browser_status",
        "browser_profile", "browser_view_source", "fetch_page", "get_news", "skip_ad" -> 4
        "whatsapp_status" -> 5
        "send_media", "find_files", "music_play", "music_control", "playlist_add",
        "playlist_show", "playlist_play", "browser_download", "browser_upload", "browser_media" -> 6
        "remember", "recall", "clip_list", "clip_save", "clip_paste", "copy_to_clipboard",
        "read_clipboard", "find_contact", "nova_contact_save", "nova_contact_edit",
        "nova_contact_delete", "nova_contact_list", "backup_now" -> 7
        "ask_gemini", "look_screen", "look_photo", "show_emotion" -> 8
        "set_alarm", "set_timer", "get_time", "schedule_task", "list_tasks", "cancel_task",
        "notify_user", "prayer_times", "calendar_events", "calendar_add", "weather" -> 9
        "open_settings", "navigate", "unlock_screen", "lock_screen", "volume",
        "set_screen_vision", "play_store_install", "get_battery", "open_app",
        "read_screen", "read_screen_text", "click_text", "tap", "swipe", "scroll",
        "type_text", "press", "hold_tap", "email_compose" -> 10
        "whatsapp_send", "whatsapp_voice", "whatsapp_call", "whatsapp_translate_chat",
        "whatsapp_translate_reply", "whatsapp_web", "call", "call_and_ask", "call_converse",
        "speak_in_call", "end_call", "set_call_rule", "list_call_rules", "clear_call_rule",
        "copy_link_send" -> 11
        "zip_fix_project" -> 12
        "github_agent" -> 13
        "deploy_code" -> 14
        "apk_bug_scan" -> 15
        "analyze_candles", "analyze_chart", "watch_candles", "watch_screen_chart" -> 16
        "termux_run" -> 17
        else -> 1
    }

    /**
     * Agent 1 (Main) delegates a high-level instruction directly to any agent (2..17),
     * keeping Main Coordinator briefly active for distribution and executing via specialist tools/Gemini.
     */
    fun delegate(ctx: Context, targetQuery: String, taskInstruction: String): String {
        val spec = find(targetQuery) ?: return "FAIL: '$targetQuery' naam ka agent nahi mila (1-17 mein se chunein)."
        if (!isEnabled(ctx, 1)) return "FAIL: Agent 1 (Main) abhi OFF hai."
        if (!isEnabled(ctx, spec.id)) return "FAIL: ${spec.title} abhi OFF hai — Agents Hub mein ON karein."

        startWork(1, "-> ${spec.shortName}")
        val cleanTask = taskInstruction.trim()
        return try {
            Keys.withAgent(spec.id) {
                when (spec.id) {
                    12 -> {
                        startWork(12, cleanTask.ifEmpty { "Fix downloaded zip" })
                        val out = ZipDoctor.process(ctx, JSONObject().put("instruction", cleanTask))
                        finishWork(12, out)
                        out
                    }
                    13 -> {
                        startWork(13, cleanTask.ifEmpty { "GitHub push & Actions" })
                        val out = GitHubAgent.executeInstruction(ctx, cleanTask)
                        finishWork(13, out)
                        out
                    }
                    15 -> {
                        startWork(15, "Scanning APK bugs -> NOVA-FILES")
                        val out = ApkBugAuditor.scanAndWriteReport(ctx, "manual")
                        finishWork(15, out)
                        out
                    }
                    17 -> {
                        startWork(17, cleanTask.ifEmpty { "Termux command" })
                        val out = runTermuxOnly(ctx, cleanTask)
                        finishWork(17, out)
                        out
                    }
                    else -> {
                        val apiKey = Keys.forAgent(ctx, spec.id)
                        if (apiKey.isEmpty()) return@withAgent "FAIL: API key nahi mili — NOVA API key set karein."
                        startWork(spec.id, cleanTask)
                        val out = runSpecialist(ctx, spec, cleanTask, apiKey)
                        finishWork(spec.id, out)
                        out
                    }
                }
            }
        } finally {
            finishWork(1, "Routed -> ${spec.shortName}")
        }
    }

    /** Agent 17 (Termux Only): strictly executes a Termux shell command and returns exact stdout/stderr output. */
    fun runTermuxOnly(ctx: Context, instruction: String): String {
        val raw = instruction.trim()
        if (raw.isEmpty()) return "FAIL: Termux command khali hai."

        val looksLikeNaturalLanguage = Regex("\\b(check|karo|batao|dikhao|please|mein|run\\s+karke)\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw) &&
            !raw.contains("&&") && !raw.contains("|") && !raw.contains(";") && !raw.startsWith("./")

        val cmd = if (looksLikeNaturalLanguage && Net.online(ctx) && Keys.forAgent(ctx, 17).isNotEmpty()) {
            val prompt = "Convert the following request into ONE single Termux bash command. " +
                "Output ONLY the raw bash command on one line (no markdown, no backticks, no explanation):\n$raw"
            val body = JSONObject().put(
                "contents",
                JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))
            )
            val res = GeminiRest.post(ctx, body, overrideKey = Keys.forAgent(ctx, 17))
            val parsed = if (res.ok) {
                try {
                    val arr = JSONObject(res.text).optJSONArray("candidates")?.optJSONObject(0)
                        ?.optJSONObject("content")?.optJSONArray("parts")
                    buildString {
                        if (arr != null) for (i in 0 until arr.length()) append(arr.optJSONObject(i)?.optString("text", "") ?: "")
                    }.replace("```bash", "").replace("```sh", "").replace("```", "").trim().lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                } catch (_: Throwable) { "" }
            } else ""
            parsed.ifEmpty { raw }
        } else {
            raw
        }

        Memory.log("termux", cmd)
        val out = TermuxBridge.run(ctx, cmd, false)
        return "$ $cmd\n$out"
    }

    private fun runSpecialist(ctx: Context, spec: AgentSpec, task: String, apiKey: String): String {
        val sys = "You are ${spec.title} inside NOVA Multi-Agent System. " +
            "Role: ${spec.role} (${spec.handles}). " +
            "Execute ONLY this assigned task using the available tools right away and reply briefly in Hinglish with the exact result. " +
            "Never perform unrelated actions.\n" + Memory.contextBlock(ctx)
        val contents = JSONArray().put(
            JSONObject().put("role", "user").put(
                "parts",
                JSONArray().put(JSONObject().put("text", "TASK FOR ${spec.title}: $task"))
            )
        )
        val tools = JSONArray().put(JSONObject().put("functionDeclarations", Tools.declarations(false)))
        for (step in 0 until 8) {
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
                .put("contents", contents)
                .put("tools", tools)
            val res = GeminiRest.post(ctx, body, overrideKey = apiKey)
            if (!res.ok) return "FAIL (${spec.shortName}): ${res.text}"
            val cand = JSONObject(res.text).optJSONArray("candidates")?.optJSONObject(0)
            val content = cand?.optJSONObject("content") ?: return "FAIL (${spec.shortName}): jawab nahi mila"
            contents.put(content)
            val parts = content.optJSONArray("parts") ?: JSONArray()
            val replies = JSONArray()
            val txt = StringBuilder()
            for (i in 0 until parts.length()) {
                val p = parts.getJSONObject(i)
                val fc = p.optJSONObject("functionCall")
                if (fc != null) {
                    val fnName = fc.optString("name")
                    val fnArgs = fc.optJSONObject("args") ?: JSONObject()
                    val out = Tools.execute(ctx, fnName, fnArgs)
                    replies.put(
                        JSONObject().put(
                            "functionResponse",
                            JSONObject().put("name", fnName).put("response", JSONObject().put("result", out))
                        )
                    )
                } else if (p.has("text")) {
                    txt.append(p.optString("text"))
                }
            }
            if (replies.length() == 0) {
                return "[${spec.shortName}] " + txt.toString().trim().ifEmpty { "Kaam mukammal." }
            }
            contents.put(JSONObject().put("role", "user").put("parts", replies))
        }
        return "[${spec.shortName}] Task steps complete."
    }

    fun formatStatus(ctx: Context): String {
        val list = snapshot(ctx)
        val working = list.count { it.status == Status.WORKING }
        val free = list.count { it.status == Status.FREE }
        val off = list.count { it.status == Status.OFF }
        return buildString {
            append("NOVA 17 Agents — WORKING: $working | FREE: $free | OFF: $off\n")
            list.forEach { info ->
                val sp = byId(info.id)
                val keyTag = if (Keys.hasCustomAgentKey(ctx, sp.id)) {
                    "OwnKey(${Keys.masked(Keys.customAgentKey(ctx, sp.id))})"
                } else {
                    "AutoKey"
                }
                val st = when (info.status) {
                    Status.WORKING -> "WORKING (${info.currentTask})"
                    Status.FREE -> "FREE"
                    Status.OFF -> "OFF"
                }
                append("#${sp.id} ${sp.shortName} [$st | $keyTag]: ${sp.role}\n")
            }
        }
    }
}
