package com.nova.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*

/**
 * Dedicated 17-Agent API Key Manager (just like NOVA Setup, for all 17 Agents):
 *  - Top: Main NOVA API Key + 2nd Fallback Key (auto-assigned to any agent left empty)
 *  - Bulk tools: Paste 17 Keys (1 per line) & Auto/Reset All
 *  - List of all 17 Agents (#1 Main .. #11 WhatsApp .. #17 Termux Only) with individual EditTexts
 *  - Blank agent key = AUTO (automatically uses NOVA's Main/Shared Key)
 */
class AgentKeysActivity : Activity() {
    private var showKeys = false
    private lateinit var summaryTv: TextView
    private lateinit var mainKeyEt: EditText
    private lateinit var secondKeyEt: EditText
    private lateinit var toggleVisBtn: Button
    private val agentInputs = LinkedHashMap<Int, EditText>()
    private val agentBadges = LinkedHashMap<Int, TextView>()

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
            setPadding(dp(16), sysDim("status_bar_height") + dp(10), dp(16), sysDim("navigation_bar_height") + dp(12))
        }

        // Header
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val backBtn = SunsetUiHelper.circleIconBtn(this, "back", "Back") { finish() }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        titleCol.addView(TextView(this).apply {
            text = "17 Agent API Keys"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.TEXT_PRIMARY)
        })
        summaryTv = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.CORAL)
        }
        titleCol.addView(summaryTv)
        toggleVisBtn = Button(this).apply {
            text = "👁 Show"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            minimumHeight = dp(48)
            setTextColor(SunsetColors.TEXT_PRIMARY)
            background = SunsetUiHelper.outlinePill(this@AgentKeysActivity, 18)
            contentDescription = "Show or hide API keys"
            setOnClickListener {
                showKeys = !showKeys
                applyVisibility()
            }
        }
        top.addView(backBtn, lp(dp(48), dp(48)))
        top.addView(titleCol, lp(0, -2, 1f))
        top.addView(toggleVisBtn, lp(-2, dp(48)))
        root.addView(top, lp(-1, -2))

        val sv = ScrollView(this).apply { isVerticalScrollBarEnabled = true }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Main NOVA Key Card (same style as SetupActivity)
        val mainCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = SunsetUiHelper.glassCard(this@AgentKeysActivity, 20)
        }
        mainCard.addView(TextView(this).apply {
            text = "NOVA MAIN API KEY (AUTO-FALLBACK)"
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(SunsetColors.CORAL)
        })
        mainCard.addView(TextView(this).apply {
            text = "Jis agent ki apni key khali hogi, wo automatically NOVA ki Main Key use karega. Aur agar apni key daalein to wo agent sirf apni key se kaam karega."
            textSize = 12f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            setPadding(0, dp(4), 0, dp(10))
        })

        val shared = Keys.allShared(this)
        mainKeyEt = styledInput("NOVA Main Gemini API key", shared.getOrElse(0) { "" })
        secondKeyEt = styledInput("2nd Fallback Gemini API key (optional)", shared.getOrElse(1) { "" })
        mainCard.addView(TextView(this).apply { text = "Main NOVA Key"; textSize = 11.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(SunsetColors.TEXT_PRIMARY) })
        mainCard.addView(mainKeyEt, lp(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(8) })
        mainCard.addView(TextView(this).apply { text = "2nd Fallback Key"; textSize = 11.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(SunsetColors.TEXT_PRIMARY) })
        mainCard.addView(secondKeyEt, lp(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(10) })

        val bulkRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bulkRow.addView(pillBtn("📋 Paste 17 Keys", "Paste multiple keys separated by lines", false) {
            openBulkPasteDialog()
        }, lp(0, dp(48), 1f).apply { rightMargin = dp(8) })
        bulkRow.addView(pillBtn("⚡ Reset to Auto", "Clear custom overrides to auto-use Main Key", false) {
            confirmResetAuto()
        }, lp(0, dp(48), 1f))
        mainCard.addView(bulkRow)
        body.addView(mainCard, lp(-1, -2).apply { bottomMargin = dp(14) })

        // Section Label
        body.addView(TextView(this).apply {
            text = "ALL 17 AGENT API KEYS (INDIVIDUAL)"
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            setPadding(dp(4), 0, dp(4), dp(8))
        })

        // 17 Agent Fields
        for (sp in NovaAgents.ALL) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = SunsetUiHelper.glassCard(this@AgentKeysActivity, 18)
            }

            val head = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val numCircle = TextView(this).apply {
                text = String.format("%02d", sp.id)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(SunsetColors.CORAL)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(SunsetColors.CORAL_BG)
                }
            }
            val nameCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, dp(8), 0)
            }
            nameCol.addView(TextView(this).apply {
                text = sp.title
                textSize = 14.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(SunsetColors.TEXT_PRIMARY)
            })
            nameCol.addView(TextView(this).apply {
                text = sp.role
                textSize = 11.5f
                setTextColor(SunsetColors.TEXT_SECONDARY)
            })
            val badge = SunsetUiHelper.badge(this, "AUTO", SunsetColors.BLUE_BG, SunsetColors.BLUE_FG)
            agentBadges[sp.id] = badge

            head.addView(numCircle, lp(dp(32), dp(32)))
            head.addView(nameCol, lp(0, -2, 1f))
            head.addView(badge, lp(-2, -2))
            card.addView(head, lp(-1, -2).apply { bottomMargin = dp(8) })

            val existing = Keys.customAgentKey(this, sp.id)
            val inputRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val et = styledInput("Auto: NOVA Main Key use hogi", existing)
            agentInputs[sp.id] = et

            val clearBtn = Button(this).apply {
                text = "Auto"
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                isAllCaps = false
                minimumHeight = dp(48)
                setTextColor(SunsetColors.CORAL)
                background = SunsetUiHelper.outlinePill(this@AgentKeysActivity, 14)
                contentDescription = "Set ${sp.title} to Auto NOVA Key"
                setOnClickListener {
                    et.setText("")
                    updateBadges()
                }
            }
            inputRow.addView(et, lp(0, -2, 1f).apply { rightMargin = dp(8) })
            inputRow.addView(clearBtn, lp(-2, dp(48)))
            card.addView(inputRow)

            body.addView(card, lp(-1, -2).apply { bottomMargin = dp(10) })
        }

        sv.addView(body)
        root.addView(sv, lp(-1, 0, 1f))

        // Bottom Save Button
        val saveAllBtn = pillBtn("💾 Save All 17 Agent Keys", "Save Main and all 17 Agent API keys", true) {
            saveAll()
        }
        root.addView(saveAllBtn, lp(-1, dp(52)).apply { topMargin = dp(10) })

        setContentView(root)
        applyVisibility()
        updateBadges()
    }

    private fun styledInput(hintText: String, initialValue: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setText(initialValue)
            setHintTextColor(SunsetColors.TEXT_MUTED)
            setTextColor(SunsetColors.TEXT_PRIMARY)
            textSize = 13.5f
            setSingleLine()
            minimumHeight = dp(48)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = SunsetUiHelper.glassInput(this@AgentKeysActivity, 14)
        }
    }

    private fun pillBtn(label: String, desc: String, primary: Boolean, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            minimumHeight = dp(48)
            contentDescription = desc
            setTextColor(if (primary) Color.WHITE else SunsetColors.TEXT_PRIMARY)
            background = if (primary) SunsetUiHelper.gradientPill(this@AgentKeysActivity, 20)
            else SunsetUiHelper.outlinePill(this@AgentKeysActivity, 20)
            setOnClickListener { onClick() }
        }
    }

    private fun applyVisibility() {
        val itype = if (showKeys) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        toggleVisBtn.text = if (showKeys) "🙈 Hide" else "👁 Show"
        listOf(mainKeyEt, secondKeyEt).forEach { et ->
            val pos = et.selectionEnd.coerceAtLeast(0)
            et.inputType = itype
            et.setSelection(pos.coerceAtMost(et.text?.length ?: 0))
        }
        agentInputs.values.forEach { et ->
            val pos = et.selectionEnd.coerceAtLeast(0)
            et.inputType = itype
            et.setSelection(pos.coerceAtMost(et.text?.length ?: 0))
        }
    }

    private fun updateBadges() {
        val hasMain = mainKeyEt.text.toString().trim().isNotEmpty() || secondKeyEt.text.toString().trim().isNotEmpty() || Keys.all(this).isNotEmpty()
        var customCount = 0
        var autoCount = 0
        for (sp in NovaAgents.ALL) {
            val valTxt = agentInputs[sp.id]?.text?.toString()?.trim().orEmpty()
            val b = agentBadges[sp.id] ?: continue
            if (valTxt.isNotEmpty()) {
                customCount++
                b.text = "OWN KEY"
                b.setTextColor(SunsetColors.GREEN_FG)
                (b.background as? GradientDrawable)?.setColor(SunsetColors.GREEN_BG)
            } else if (hasMain) {
                autoCount++
                b.text = "AUTO KEY"
                b.setTextColor(SunsetColors.BLUE_FG)
                (b.background as? GradientDrawable)?.setColor(SunsetColors.BLUE_BG)
            } else {
                b.text = "NO KEY"
                b.setTextColor(SunsetColors.CORAL)
                (b.background as? GradientDrawable)?.setColor(SunsetColors.CORAL_BG)
            }
        }
        summaryTv.text = "$customCount Own Keys • $autoCount Auto (NOVA Key)"
    }

    private fun openBulkPasteDialog() {
        val et = EditText(this).apply {
            hint = "Paste 1 to 17 Gemini API keys (ek line mein ek key)..."
            minLines = 7
            maxLines = 14
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), 0)
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("Paste up to 17 Agent API Keys")
            .setMessage("Har line par ek key paste karein. Agent 1 se 17 tak sequence mein fill ho jayengi; jo khali bachen un mein NOVA Main Key auto lagegi.")
            .setView(box)
            .setPositiveButton("Apply & Save") { _, _ ->
                val list = Keys.parseBulkKeys(et.text.toString())
                if (list.isEmpty()) {
                    Toast.makeText(this, "Koi valid API key nahi mili", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                for (i in NovaAgents.ALL.indices) {
                    val sp = NovaAgents.ALL[i]
                    if (i < list.size) {
                        agentInputs[sp.id]?.setText(list[i])
                    }
                }
                if (mainKeyEt.text.toString().trim().isEmpty()) {
                    mainKeyEt.setText(list.first())
                }
                saveAll()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmResetAuto() {
        AlertDialog.Builder(this)
            .setTitle("Reset all 17 Agents to Auto?")
            .setMessage("Is se sab 17 agents ki custom overrides hat jayengi aur sab NOVA ki Main Key automatically use karenge.")
            .setPositiveButton("Reset to Auto") { _, _ ->
                Keys.clearAllCustomAgentKeys(this)
                agentInputs.values.forEach { it.setText("") }
                updateBadges()
                Toast.makeText(this, "All 17 agents set to Auto (NOVA Key)", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveAll() {
        val mKey = mainKeyEt.text.toString().trim()
        val sKey = secondKeyEt.text.toString().trim()
        Keys.savePrimary(this, mKey)
        Keys.saveSecond(this, sKey)

        val map = LinkedHashMap<Int, String>()
        for (sp in NovaAgents.ALL) {
            map[sp.id] = agentInputs[sp.id]?.text?.toString()?.trim().orEmpty()
        }
        Keys.saveAllAgentKeys(this, map)

        // Sync mainKeyEt if Keys.saveAllAgentKeys auto-promoted first agent key
        if (mKey.isEmpty()) {
            val promoted = Keys.allShared(this).firstOrNull().orEmpty()
            if (promoted.isNotEmpty()) mainKeyEt.setText(promoted)
        }

        updateBadges()
        val customCnt = Keys.customAgentCount(this)
        val autoCnt = NovaAgents.ALL.size - customCnt
        Toast.makeText(
            this,
            "Saved! $customCnt Custom Keys + $autoCnt Auto Agents ready",
            Toast.LENGTH_LONG
        ).show()
    }
}
