package com.nova.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.*

/**
 * NOVA Private Contact Book (Nam / Number / Kya lagta hai — numbered 1, 2, 3...)
 * + Strict 5000+ Phonebook Skip Toggle + User Profile Description + Reminders & Memory.
 */
class ProfileActivity : Activity() {
    private lateinit var box: LinearLayout
    private lateinit var contactsListBox: LinearLayout
    private lateinit var contactsCountTv: TextView
    private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Memory.init(this)
        val prefs = getSharedPreferences("nova", MODE_PRIVATE)
        val sv = ScrollView(this).apply {
            background = SunsetUiHelper.pageBg()
            fitsSystemWindows = true
        }
        box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(48))
        }
        sv.addView(box)
        setContentView(sv)

        // Top Header with accessible 48dp Back button
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        val backBtn = SunsetUiHelper.circleIconBtn(this, "chevron", "Back") { finish() }.apply {
            rotation = 180f
        }
        topBar.addView(backBtn, LinearLayout.LayoutParams(dp(48), dp(48)))
        topBar.addView(TextView(this).apply {
            text = "NOVA Contacts & Profile"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.TEXT_PRIMARY)
            setPadding(dp(12), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(topBar)

        // ===== 1) Toggle Card: Skip 5000+ Phone Contacts =====
        val filterCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SunsetUiHelper.glassCard(this@ProfileActivity, 18)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val swRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
        }
        val swLabel = TextView(this).apply {
            text = "Sirf NOVA Contacts Use Karein"
            textSize = 15.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.TEXT_PRIMARY)
        }
        val sw = Switch(this).apply {
            isChecked = NovaContacts.onlyNovaContacts(this@ProfileActivity)
            contentDescription = "Only use NOVA private contacts and ignore phonebook"
            minimumHeight = dp(48)
            minimumWidth = dp(56)
            setOnCheckedChangeListener { _, checked ->
                NovaContacts.setOnlyNovaContacts(this@ProfileActivity, checked)
                Toast.makeText(
                    this@ProfileActivity,
                    if (checked) "ON: NOVA sirf apni contact list dekhegi (phone contacts skip)"
                    else "OFF: NOVA phone contacts bhi dekh sakti hai",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        swRow.addView(swLabel, LinearLayout.LayoutParams(0, -2, 1f))
        swRow.addView(sw)
        filterCard.addView(swRow)
        filterCard.addView(TextView(this).apply {
            text = "Jab ON ho, NOVA aapke 5000+ phone contacts nahi dekhegi. Agar kisi ka number is list mein na mila to saaf bata degi 'number nahi mila' aur task close kar degi."
            textSize = 12.5f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            setPadding(0, dp(4), 0, 0)
        })
        box.addView(filterCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        // ===== 2) Add Contact Form (Nam / Number / Kya lagta hai) =====
        head("1) Naya Contact Add Karein")
        val addCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SunsetUiHelper.glassCard(this@ProfileActivity, 18)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        fun fieldLabel(t: String) = TextView(this).apply {
            text = t
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.CORAL)
            setPadding(dp(4), dp(6), 0, dp(4))
        }

        fun styledInput(hintText: String, type: Int = InputType.TYPE_CLASS_TEXT): EditText = EditText(this).apply {
            hint = hintText
            setTextColor(SunsetColors.TEXT_PRIMARY)
            setHintTextColor(SunsetColors.TEXT_MUTED)
            inputType = type
            setSingleLine()
            minimumHeight = dp(48)
            background = SunsetUiHelper.glassInput(this@ProfileActivity, 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val nameIn = styledInput("Nam (e.g. Sajid, ISHAQ)")
        val numIn = styledInput("Number (e.g. 92317031134)", InputType.TYPE_CLASS_PHONE)
        val relIn = styledInput("Kya lagta hai (e.g. Bro, 2 number, Dost)")

        addCard.addView(fieldLabel("Add Nam"))
        addCard.addView(nameIn, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        addCard.addView(fieldLabel("Number"))
        addCard.addView(numIn, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        addCard.addView(fieldLabel("Kya lagta hai"))
        addCard.addView(relIn, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val addBtn = Button(this).apply {
            text = "+ Save to NOVA Contacts"
            setTextColor(Color.WHITE)
            isAllCaps = false
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            minimumHeight = dp(48)
            background = SunsetUiHelper.gradientPill(this@ProfileActivity, 24)
            contentDescription = "Save new contact to NOVA contact list"
            setOnClickListener {
                val nm = nameIn.text.toString().trim()
                val num = numIn.text.toString().trim()
                val rel = relIn.text.toString().trim()
                if (num.filter { it.isDigit() }.length < 7) {
                    Toast.makeText(this@ProfileActivity, "Sahi phone number likhein (kam az kam 7 digits)", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (nm.isEmpty() && rel.isEmpty()) {
                    Toast.makeText(this@ProfileActivity, "Kam az kam Nam ya Kya lagta hai likhein", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val (idx, saved) = NovaContacts.addOrUpdate(this@ProfileActivity, nm, num, rel)
                nameIn.setText("")
                numIn.setText("")
                relIn.setText("")
                renderContacts()
                Toast.makeText(this@ProfileActivity, "#$idx ${saved.name} save ho gaya!", Toast.LENGTH_SHORT).show()
            }
        }
        addCard.addView(addBtn, LinearLayout.LayoutParams(-1, dp(48)))
        box.addView(addCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // ===== 3) Numbered Contact List (1, 2, 3...) with Edit / Delete =====
        contactsCountTv = TextView(this).apply {
            textSize = 16.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.CORAL)
            setPadding(0, dp(10), 0, dp(8))
        }
        box.addView(contactsCountTv)

        contactsListBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(contactsListBox)
        renderContacts()

        // ===== 4) Extra Description / Country Code / Reminders / Memory =====
        head("2) Country Code & Profile Notes (Optional)")
        text("Country code (0 se shuru hone wale numbers ke liye, e.g. 92) aur extra personal notes:")
        val cc = EditText(this).apply {
            setTextColor(SunsetColors.TEXT_PRIMARY)
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
            minimumHeight = dp(48)
            background = SunsetUiHelper.glassCard(this@ProfileActivity, 14)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setText(prefs.getString("cc", "92") ?: "92")
        }
        box.addView(cc, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(8) })

        val desc = EditText(this).apply {
            setTextColor(SunsetColors.TEXT_PRIMARY)
            setHintTextColor(SunsetColors.TEXT_MUTED)
            hint = "Mera naam ISHAQ hai...\nExtra notes ya rules..."
            background = SunsetUiHelper.glassCard(this@ProfileActivity, 14)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            gravity = Gravity.TOP
            setText(prefs.getString("desc", "") ?: "")
        }
        box.addView(desc)
        btn("💾 Save Profile & Country Code") {
            prefs.edit()
                .putString("desc", desc.text.toString())
                .putString("cc", cc.text.toString().filter { it.isDigit() }.ifEmpty { "92" })
                .apply()
            Backup.saveProfile(this)
            Toast.makeText(this, "Profile & Country Code saved!", Toast.LENGTH_SHORT).show()
        }

        head("3) Scheduled Tasks / Reminders")
        val tasks = TaskStore.all(this)
        text(if (tasks.isEmpty()) "Koi scheduled task nahi hai." else tasks.joinToString("\n") { TaskStore.describe(it) })

        head("4) Yaaddaasht (Notes & Recent Log)")
        text(Memory.notes(this).takeLast(40).reversed().joinToString("\n").ifEmpty { "Abhi koi note save nahi." })
        text("Memory size: ${Memory.sizeBytes(this) / 1024} KB (limit 30 MB) | Backup: /sdcard/NOVA-FILES")
        btn("🗑 Yaaddaasht saaf karo") {
            AlertDialog.Builder(this).setMessage("Saari baat-cheet aur notes delete kar dun?")
                .setPositiveButton("Haan") { _, _ -> Memory.clearAll(this); recreate() }.setNegativeButton("Nahi", null).show()
        }
    }

    private fun renderContacts() {
        contactsListBox.removeAllViews()
        val list = NovaContacts.all(this)
        contactsCountTv.text = "Saved NOVA Contacts (${list.size})"
        if (list.isEmpty()) {
            val emptyCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = SunsetUiHelper.glassCard(this@ProfileActivity, 16)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }
            emptyCard.addView(TextView(this).apply {
                text = "Abhi list khali hai.\nUpar Nam, Number aur Kya lagta hai add karein — ya chat/number dikha kar NOVA se bolein: 'ise save kar lo yeh mera Bro hai'."
                textSize = 13.5f
                setTextColor(SunsetColors.TEXT_SECONDARY)
            })
            contactsListBox.addView(emptyCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            return
        }

        list.forEachIndexed { idx, c ->
            val numIndex = idx + 1
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = SunsetUiHelper.glassCard(this@ProfileActivity, 18)
                setPadding(dp(16), dp(14), dp(16), dp(12))
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titleTv = TextView(this).apply {
                text = "$numIndex. ${c.name}"
                textSize = 16.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(SunsetColors.TEXT_PRIMARY)
            }
            topRow.addView(titleTv, LinearLayout.LayoutParams(0, -2, 1f))
            if (c.relation.isNotEmpty()) {
                topRow.addView(
                    SunsetUiHelper.badge(this, c.relation, SunsetColors.CORAL_BG, SunsetColors.CORAL)
                )
            }
            card.addView(topRow)

            card.addView(TextView(this).apply {
                text = c.number
                textSize = 14.5f
                setTextColor(SunsetColors.BLUE_FG)
                typeface = Typeface.MONOSPACE
                setPadding(0, dp(4), 0, dp(4))
            })

            card.addView(TextView(this).apply {
                text = if (c.relation.isNotEmpty()) "Kya lagta hai: ${c.relation}" else "Kya lagta hai: —"
                textSize = 12.5f
                setTextColor(SunsetColors.TEXT_SECONDARY)
                setPadding(0, 0, 0, dp(8))
            })

            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
            }
            val editBtn = Button(this).apply {
                text = "✏️ Edit"
                textSize = 13f
                isAllCaps = false
                setTextColor(SunsetColors.CORAL)
                minimumHeight = dp(48)
                background = SunsetUiHelper.outlinePill(this@ProfileActivity, 20, SunsetColors.CORAL)
                setPadding(dp(14), 0, dp(14), 0)
                contentDescription = "Edit contact ${c.name}"
                setOnClickListener { showEditDialog(numIndex, c) }
            }
            val delBtn = Button(this).apply {
                text = "🗑 Delete"
                textSize = 13f
                isAllCaps = false
                setTextColor(Color.parseColor("#DC2626"))
                minimumHeight = dp(48)
                background = SunsetUiHelper.outlinePill(this@ProfileActivity, 20, Color.parseColor("#DC2626"))
                setPadding(dp(14), 0, dp(14), 0)
                contentDescription = "Delete contact ${c.name}"
                setOnClickListener {
                    AlertDialog.Builder(this@ProfileActivity)
                        .setTitle("Delete Contact")
                        .setMessage("#$numIndex ${c.name} (${c.number}) ko NOVA list se delete kar dein?")
                        .setPositiveButton("Delete") { _, _ ->
                            NovaContacts.deleteById(this@ProfileActivity, c.id)
                            renderContacts()
                            Toast.makeText(this@ProfileActivity, "${c.name} delete ho gaya", Toast.LENGTH_SHORT).show()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
            btnRow.addView(editBtn, LinearLayout.LayoutParams(-2, dp(48)).apply { rightMargin = dp(8) })
            btnRow.addView(delBtn, LinearLayout.LayoutParams(-2, dp(48)))
            card.addView(btnRow)

            contactsListBox.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
    }

    private fun showEditDialog(index: Int, c: NovaContact) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(8))
        }
        val nmIn = EditText(this).apply { hint = "Nam"; setText(c.name); setSingleLine() }
        val numIn = EditText(this).apply {
            hint = "Number"
            setText(c.number)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_PHONE
        }
        val relIn = EditText(this).apply { hint = "Kya lagta hai (e.g. Bro, 2 number)"; setText(c.relation); setSingleLine() }
        wrap.addView(nmIn)
        wrap.addView(numIn)
        wrap.addView(relIn)

        AlertDialog.Builder(this)
            .setTitle("Edit #$index ${c.name}")
            .setView(wrap)
            .setPositiveButton("Save") { _, _ ->
                val newName = nmIn.text.toString().trim()
                val newNum = numIn.text.toString().trim()
                val newRel = relIn.text.toString().trim()
                if (newNum.filter { it.isDigit() }.length < 7) {
                    Toast.makeText(this, "Valid number likhein", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                NovaContacts.edit(this, c.id, newName.ifEmpty { c.name }, newNum, newRel)
                renderContacts()
                Toast.makeText(this, "#$index update ho gaya!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun head(t: String) = box.addView(TextView(this).apply {
        text = t; textSize = 17f; typeface = Typeface.DEFAULT_BOLD; setTextColor(SunsetColors.CORAL); setPadding(0, dp(16), 0, dp(6))
    })

    private fun text(t: String) = box.addView(TextView(this).apply {
        text = t; textSize = 13f; setTextColor(SunsetColors.TEXT_SECONDARY)
    })

    private fun btn(t: String, a: () -> Unit) = box.addView(Button(this).apply {
        text = t; setTextColor(Color.WHITE); isAllCaps = false; minimumHeight = dp(48)
        background = SunsetUiHelper.gradientPill(this@ProfileActivity, 22)
        setOnClickListener { a() }
    }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10); bottomMargin = dp(10) })
}
