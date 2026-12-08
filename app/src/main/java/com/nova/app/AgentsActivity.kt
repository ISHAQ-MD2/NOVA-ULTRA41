package com.nova.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import org.json.JSONObject

/**
 * NOVA 17-Agent Control Hub:
 *  - Shows live WORKING / FREE / OFF telemetry for all 17 specialized agents
 *  - Shared Gemini API Keys (Primary + 2nd fallback + GitHub Token) + optional per-agent Custom Key
 *  - Direct launch panels for WhatsApp Web (in-browser), Agent 12 (Zip Fixer & Rename),
 *    Agent 13 (GitHub Actions runner/push), Agent 15 (APK Bug Scanner), and Agent 17 (Termux Command Runner)
 */
class AgentsActivity : Activity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var summaryTv: TextView
    private lateinit var keysSubtitleTv: TextView
    private lateinit var agentsListBox: LinearLayout

    private val refreshRun = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                refreshAgentCards()
                h.postDelayed(this, 1500L)
            }
        }
    }

    private fun dp(x: Int) = SunsetUiHelper.dp(this, x)
    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    private fun sysDim(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.parseColor("#080D1B")
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SunsetUiHelper.pageBg()
            setPadding(dp(16), sysDim("status_bar_height") + dp(10), dp(16), sysDim("navigation_bar_height") + dp(14))
        }

        // Top Bar
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        val backBtn = SunsetUiHelper.circleIconBtn(this, "back", "Back") { finish() }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        titleCol.addView(TextView(this).apply {
            text = "NOVA 17 Live Agents"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.TEXT_PRIMARY)
        })
        summaryTv = TextView(this).apply {
            text = "Initializing agents..."
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.CORAL)
        }
        titleCol.addView(summaryTv)
        val refreshBtn = SunsetUiHelper.circleIconBtn(this, "sparkle", "Refresh Agents") { refreshAgentCards() }
        top.addView(backBtn, lp(dp(48), dp(48)))
        top.addView(titleCol, lp(0, -2, 1f))
        top.addView(refreshBtn, lp(dp(48), dp(48)))
        root.addView(top, lp(-1, -2))

        val sv = ScrollView(this).apply { isVerticalScrollBarEnabled = true }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Shared API Key & GitHub Token Card
        val keyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = SunsetUiHelper.glassCard(this@AgentsActivity, 20)
        }
        keyCard.addView(TextView(this).apply {
            text = "SHARED API KEY POOL & TOKENS"
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(SunsetColors.CORAL)
        })
        keysSubtitleTv = TextView(this).apply {
            textSize = 12.5f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            setPadding(0, dp(4), 0, dp(10))
        }
        keyCard.addView(keysSubtitleTv)

        val keyBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        keyBtnRow.addView(actionPill("🔑 17 Agent Keys", "Add all 17 Agent API keys at once", primary = true) {
            startActivity(Intent(this, AgentKeysActivity::class.java))
        }, lp(0, dp(48), 1f).apply { rightMargin = dp(8) })
        keyBtnRow.addView(actionPill("🔑 Main Key", "Configure shared Gemini API keys") { editSharedKeysDialog() }, lp(0, dp(48), 1f).apply { rightMargin = dp(8) })
        keyBtnRow.addView(actionPill("⌥ GitHub", "Configure GitHub Token for Agent 13") { editGithubTokenDialog() }, lp(0, dp(48), 1f))
        keyCard.addView(keyBtnRow)
        body.addView(keyCard, lp(-1, -2).apply { bottomMargin = dp(12) })

        // Quick Specialist Actions (WhatsApp Web, Zip Fixer 12, GitHub Actions 13, APK Bug Scan 15)
        val quickCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = SunsetUiHelper.glassCard(this@AgentsActivity, 20)
        }
        quickCard.addView(TextView(this).apply {
            text = "SPECIALIST QUICK LAUNCH"
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(SunsetColors.CORAL)
            setPadding(0, 0, 0, dp(8))
        })
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(actionPill("💬 WhatsApp Web", "Open web.whatsapp.com inside NOVA Browser", primary = true) {
            NovaBrowser.openWhatsAppWebUi(this)
        }, lp(0, dp(48), 1f).apply { rightMargin = dp(8) })
        row1.addView(actionPill("🛠 Zip Fixer (#12)", "Fix downloaded zip & replace name/number") {
            zipFixerDialog()
        }, lp(0, dp(48), 1f))
        quickCard.addView(row1, lp(-1, -2).apply { bottomMargin = dp(8) })

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(actionPill("⌥ GitHub / Actions (#13)", "Push repo or run GitHub Actions") {
            githubAgentDialog()
        }, lp(0, dp(48), 1f).apply { rightMargin = dp(8) })
        row2.addView(actionPill("🐞 APK Bug Scan (#15)", "Scan NOVA APK bugs -> NOVA-FILES") {
            runBugScan()
        }, lp(0, dp(48), 1f))
        quickCard.addView(row2)
        body.addView(quickCard, lp(-1, -2).apply { bottomMargin = dp(14) })

        // Section Label for 17 Agents
        body.addView(TextView(this).apply {
            text = "ALL 17 AGENTS (LIVE STATUS)"
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            setPadding(dp(4), 0, dp(4), dp(8))
        })

        agentsListBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(agentsListBox, lp(-1, -2))

        sv.addView(body)
        root.addView(sv, lp(-1, 0, 1f))
        setContentView(root)

        refreshKeySubtitle()
        refreshAgentCards()
    }

    override fun onResume() {
        super.onResume()
        refreshKeySubtitle()
        h.removeCallbacks(refreshRun)
        h.post(refreshRun)
    }

    override fun onPause() {
        super.onPause()
        h.removeCallbacks(refreshRun)
    }

    private fun actionPill(label: String, desc: String, primary: Boolean = false, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            minimumHeight = dp(48)
            contentDescription = desc
            setTextColor(if (primary) Color.WHITE else SunsetColors.TEXT_PRIMARY)
            background = if (primary) SunsetUiHelper.gradientPill(this@AgentsActivity, 18)
            else SunsetUiHelper.outlinePill(this@AgentsActivity, 18)
            setOnClickListener { onClick() }
        }
    }

    private fun refreshKeySubtitle() {
        val all = Keys.all(this)
        val customCnt = Keys.customAgentCount(this)
        val autoCnt = NovaAgents.ALL.size - customCnt
        val pStatus = if (all.isNotEmpty()) "Active (${all.size} key)" else "Missing"
        val ghStatus = if (Keys.githubToken(this).isNotEmpty()) "Saved ✅" else "Termux / Optional"
        keysSubtitleTv.text = "Shared Pool: $pStatus • 17 Agents: $customCnt Own Key + $autoCnt Auto • GitHub: $ghStatus\nHar agent apni custom key se kaam karta hai; khali agent khud NOVA Main Key use karega."
    }

    private fun refreshAgentCards() {
        val snap = NovaAgents.snapshot(this)
        val working = snap.count { it.status == NovaAgents.Status.WORKING }
        val free = snap.count { it.status == NovaAgents.Status.FREE }
        val off = snap.count { it.status == NovaAgents.Status.OFF }
        summaryTv.text = "$working Working • $free Free • $off Off"

        agentsListBox.removeAllViews()
        for (info in snap) {
            val sp = NovaAgents.byId(info.id)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = SunsetUiHelper.glassCard(this@AgentsActivity, 18)
            }

            // Top line: #ID Title + Status Badge + Switch
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val numCircle = TextView(this).apply {
                text = String.format("%02d", sp.id)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(if (info.status == NovaAgents.Status.WORKING) Color.WHITE else SunsetColors.CORAL)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (info.status == NovaAgents.Status.WORKING) SunsetColors.CORAL else SunsetColors.CORAL_BG)
                }
            }
            val titleCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, dp(6), 0)
            }
            titleCol.addView(TextView(this).apply {
                text = sp.title
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(SunsetColors.TEXT_PRIMARY)
            })
            titleCol.addView(TextView(this).apply {
                text = sp.role
                textSize = 12f
                setTextColor(SunsetColors.TEXT_SECONDARY)
            })

            val (badgeBg, badgeFg, badgeTxt) = when (info.status) {
                NovaAgents.Status.WORKING -> Triple(SunsetColors.BLUE_BG, SunsetColors.BLUE_FG, "WORKING")
                NovaAgents.Status.FREE -> Triple(SunsetColors.GREEN_BG, SunsetColors.GREEN_FG, "FREE")
                NovaAgents.Status.OFF -> Triple(SunsetColors.CORAL_BG, SunsetColors.CORAL, "OFF")
            }
            val badge = SunsetUiHelper.badge(this, badgeTxt, badgeBg, badgeFg)

            val sw = Switch(this).apply {
                isChecked = info.status != NovaAgents.Status.OFF
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                contentDescription = "Toggle ${sp.title}"
                setOnCheckedChangeListener { _, checked ->
                    NovaAgents.setEnabled(this@AgentsActivity, sp.id, checked)
                    refreshAgentCards()
                }
            }

            top.addView(numCircle, lp(dp(34), dp(34)))
            top.addView(titleCol, lp(0, -2, 1f))
            top.addView(badge, lp(-2, -2).apply { rightMargin = dp(4) })
            top.addView(sw, lp(-2, -2))
            card.addView(top)

            // Current task / last result line
            val detailText = when {
                info.status == NovaAgents.Status.WORKING && info.currentTask.isNotEmpty() -> "▶ Active: ${info.currentTask}"
                info.lastResult.isNotEmpty() -> "Last (${info.runCount}x): ${info.lastResult}"
                else -> sp.handles
            }
            card.addView(TextView(this).apply {
                text = detailText
                textSize = 11.5f
                maxLines = 2
                setTextColor(if (info.status == NovaAgents.Status.WORKING) SunsetColors.BLUE_FG else SunsetColors.TEXT_SECONDARY)
                setPadding(dp(44), dp(4), 0, dp(8))
            })

            // Bottom buttons: Key Mode + Run
            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(44), 0, 0, 0)
            }
            val customOn = Keys.hasCustomAgentKey(this, sp.id)
            val keyLabel = if (customOn) {
                "🔑 Own (${Keys.masked(Keys.customAgentKey(this, sp.id))})"
            } else {
                "⚡ Auto (NOVA Key)"
            }
            val keyBtn = Button(this).apply {
                text = keyLabel
                textSize = 11.5f
                isAllCaps = false
                minimumHeight = dp(48)
                setTextColor(if (customOn) SunsetColors.GREEN_FG else SunsetColors.TEXT_PRIMARY)
                background = SunsetUiHelper.outlinePill(this@AgentsActivity, 14)
                contentDescription = "Set API Key for ${sp.title}"
                setOnClickListener { editAgentKeyDialog(sp) }
            }
            val runBtn = Button(this).apply {
                text = when (sp.id) {
                    15 -> "Scan Now"
                    17 -> "Run Termux"
                    else -> "Run Agent"
                }
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                isAllCaps = false
                minimumHeight = dp(48)
                setTextColor(Color.WHITE)
                background = SunsetUiHelper.gradientPill(this@AgentsActivity, 14)
                contentDescription = "Run ${sp.title}"
                setOnClickListener {
                    when (sp.id) {
                        12 -> zipFixerDialog()
                        13 -> githubAgentDialog()
                        15 -> runBugScan()
                        17 -> termuxOnlyDialog()
                        else -> runAgentPromptDialog(sp)
                    }
                }
            }
            btnRow.addView(keyBtn, lp(0, dp(48), 1f).apply { rightMargin = dp(8) })
            btnRow.addView(runBtn, lp(0, dp(48), 1f))
            card.addView(btnRow)

            agentsListBox.addView(card, lp(-1, -2).apply { bottomMargin = dp(10) })
        }
    }

    private fun editSharedKeysDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }
        val cur = Keys.all(this)
        val k1Et = EditText(this).apply {
            hint = "Primary Gemini API Key (shared with all agents)"
            setText(cur.getOrElse(0) { "" })
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        val k2Et = EditText(this).apply {
            hint = "2nd Fallback Gemini Key (optional)"
            setText(cur.getOrElse(1) { "" })
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        box.addView(TextView(this).apply { text = "Main Gemini API Key"; textSize = 12f; setTextColor(SunsetColors.TEXT_SECONDARY) })
        box.addView(k1Et)
        box.addView(TextView(this).apply { text = "Fallback Gemini API Key"; textSize = 12f; setTextColor(SunsetColors.TEXT_SECONDARY); setPadding(0, dp(8), 0, 0) })
        box.addView(k2Et)

        AlertDialog.Builder(this)
            .setTitle("Shared NOVA API Keys")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                Keys.savePrimary(this, k1Et.text.toString())
                Keys.saveSecond(this, k2Et.text.toString())
                refreshKeySubtitle()
                Toast.makeText(this, "Shared Gemini API Keys saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun editGithubTokenDialog() {
        val et = EditText(this).apply {
            hint = "GitHub Personal Access Token (repo + workflow scopes)"
            setText(Keys.githubToken(this@AgentsActivity))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("Agent 13 GitHub Token")
            .setMessage("Optional if Termux 'gh auth login' is already signed in. Needed for direct REST upload/Actions trigger.")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                Keys.saveGithubToken(this, et.text.toString())
                refreshKeySubtitle()
                Toast.makeText(this, "GitHub Token saved", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Clear") { _, _ ->
                Keys.saveGithubToken(this, "")
                refreshKeySubtitle()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun editAgentKeyDialog(sp: NovaAgents.AgentSpec) {
        val existing = Keys.customAgentKey(this, sp.id)
        val sharedNow = Keys.activeShared(this)
        val et = EditText(this).apply {
            hint = "Leave empty for Auto (NOVA Main Key)"
            setText(existing)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        val showCb = CheckBox(this).apply {
            text = "Show key"
            setOnCheckedChangeListener { _, checked ->
                et.inputType = if (checked) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                et.setSelection(et.text?.length ?: 0)
            }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
            addView(et)
            addView(showCb)
        }
        val statusMsg = if (existing.isNotEmpty()) {
            "Apni Key active (${Keys.masked(existing)}). ${sp.title} apni is API key se kaam karega."
        } else if (sharedNow.isNotEmpty()) {
            "Abhi Auto Mode ON hai (${Keys.masked(sharedNow)}). Apni alag API key daal kar Save karein."
        } else {
            "Koi key set nahi hai — apni Gemini API key daalein."
        }
        AlertDialog.Builder(this)
            .setTitle("${sp.title} API Key")
            .setMessage(statusMsg)
            .setView(box)
            .setPositiveButton("Save Own Key") { _, _ ->
                Keys.saveForAgent(this, sp.id, et.text.toString())
                refreshKeySubtitle()
                refreshAgentCards()
                Toast.makeText(this, "${sp.shortName} key saved", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Auto (NOVA Key)") { _, _ ->
                Keys.saveForAgent(this, sp.id, "")
                refreshKeySubtitle()
                refreshAgentCards()
                Toast.makeText(this, "${sp.shortName} set to Auto NOVA Key", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runAgentPromptDialog(sp: NovaAgents.AgentSpec) {
        val et = EditText(this).apply {
            hint = "Command for ${sp.title}..."
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("Run ${sp.title}")
            .setView(box)
            .setPositiveButton("Run") { _, _ ->
                val cmd = et.text.toString().trim()
                if (cmd.isEmpty()) return@setPositiveButton
                Toast.makeText(this, "Running ${sp.shortName}...", Toast.LENGTH_SHORT).show()
                Thread {
                    val out = NovaAgents.delegate(applicationContext, sp.id.toString(), cmd)
                    runOnUiThread {
                        refreshAgentCards()
                        showResultDialog(sp.title, out)
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun zipFixerDialog() {
        val prefs = getSharedPreferences("nova", MODE_PRIVATE)
        val defName = Personas.userName(this)
        val defNum = (prefs.getString("user_contact", "") ?: "").ifBlank { "923141613159" }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
        }
        val zipEt = EditText(this).apply { hint = "Zip filename (khali = newest zip in Download)" }
        val oldNameEt = EditText(this).apply { hint = "Old author/brand name (optional, auto-detected)" }
        val oldNumEt = EditText(this).apply { hint = "Old phone number (optional, auto-detected)" }
        val newNameEt = EditText(this).apply { hint = "Your Name"; setText(defName) }
        val newNumEt = EditText(this).apply { hint = "Your Number"; setText(defNum); inputType = InputType.TYPE_CLASS_PHONE }

        box.addView(zipEt); box.addView(oldNameEt); box.addView(oldNumEt); box.addView(newNameEt); box.addView(newNumEt)
        AlertDialog.Builder(this)
            .setTitle("Agent 12: Zip Error Fix & Rebrand")
            .setMessage("Reads all 100+ files in the zip, fixes code bugs via Gemini, replaces old name/number, renames matching files & saves new zip in the same Download folder.")
            .setView(box)
            .setPositiveButton("Start Fix & Zip") { _, _ ->
                Toast.makeText(this, "Agent 12 scanning & fixing zip...", Toast.LENGTH_LONG).show()
                val args = JSONObject()
                    .put("zip_query", zipEt.text.toString().trim())
                    .put("old_name", oldNameEt.text.toString().trim())
                    .put("old_number", oldNumEt.text.toString().trim())
                    .put("new_name", newNameEt.text.toString().trim().ifEmpty { defName })
                    .put("new_number", newNumEt.text.toString().trim().ifEmpty { defNum })
                    .put("fix_code_errors", true)
                Thread {
                    NovaAgents.startWork(12, "Fix ${zipEt.text.toString().ifBlank { "latest zip" }}")
                    val out = try { ZipDoctor.process(applicationContext, args) } finally { NovaAgents.finishWork(12, "Done") }
                    runOnUiThread {
                        refreshAgentCards()
                        showResultDialog("Agent 12 Zip Result", out)
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun githubAgentDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
        }
        val repoEt = EditText(this).apply { hint = "Repo name (e.g. my-app or user/repo)"; setText("nova-project") }
        val cmdEt = EditText(this).apply { hint = "Custom GitHub Actions command (optional)" }
        box.addView(repoEt); box.addView(cmdEt)

        AlertDialog.Builder(this)
            .setTitle("Agent 13: GitHub & Actions")
            .setView(box)
            .setPositiveButton("Push & Run Actions") { _, _ ->
                runGithub("run_action", repoEt.text.toString(), cmdEt.text.toString())
            }
            .setNeutralButton("Check Runs") { _, _ ->
                runGithub("status", repoEt.text.toString(), "")
            }
            .setNegativeButton("Open in Browser") { _, _ ->
                GitHubAgent.openRepoInBrowser(this, repoEt.text.toString())
            }
            .show()
    }

    private fun runGithub(action: String, repo: String, cmd: String) {
        Toast.makeText(this, "Agent 13 running $action...", Toast.LENGTH_SHORT).show()
        val args = JSONObject()
            .put("action", action)
            .put("repo_name", repo.trim())
            .put("workflow_command", cmd.trim())
        Thread {
            NovaAgents.startWork(13, "$action $repo")
            val out = try { GitHubAgent.run(applicationContext, args) } finally { NovaAgents.finishWork(13, "Done") }
            runOnUiThread {
                refreshAgentCards()
                showResultDialog("Agent 13 GitHub", out)
            }
        }.start()
    }

    private fun termuxOnlyDialog() {
        val et = EditText(this).apply {
            hint = "Termux command (e.g. ls -la, pwd, python3 --version, pkg list-installed)"
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("Agent 17: Termux Command Only")
            .setMessage("Sirf Termux command run hogi aur seedha output wapas milega.")
            .setView(box)
            .setPositiveButton("Run in Termux") { _, _ ->
                val cmd = et.text.toString().trim()
                if (cmd.isEmpty()) return@setPositiveButton
                Toast.makeText(this, "Agent 17 running in Termux...", Toast.LENGTH_SHORT).show()
                Thread {
                    val out = NovaAgents.delegate(applicationContext, "17", cmd)
                    runOnUiThread {
                        refreshAgentCards()
                        showResultDialog("Agent 17 Termux Output", out)
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runBugScan() {
        Toast.makeText(this, "Agent 15 scanning NOVA APK bugs...", Toast.LENGTH_SHORT).show()
        Thread {
            val out = ApkBugAuditor.scanAndWriteReport(applicationContext, "hub-button")
            val latest = try { ApkBugAuditor.latestReport(applicationContext).readText() } catch (_: Throwable) { out }
            runOnUiThread {
                refreshAgentCards()
                showResultDialog("Agent 15 APK Bug Report (NOVA-FILES)", latest)
            }
        }.start()
    }

    private fun showResultDialog(title: String, msg: String) {
        val tv = TextView(this).apply {
            text = msg
            textSize = 13f
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setTextIsSelectable(true)
        }
        val sv = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this).setTitle(title).setView(sv).setPositiveButton("OK", null).show()
    }
}
