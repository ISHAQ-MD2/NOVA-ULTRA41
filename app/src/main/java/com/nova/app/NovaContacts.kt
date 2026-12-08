package com.nova.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class NovaContact(
    val id: String,
    val name: String,
    val number: String,
    val relation: String,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * NOVA Private Contact Book:
 * Keeps curated Name + Number + "Kya lagta hai" (Relation/Tag) entries numbered 1, 2, 3...
 * When `onlyNovaContacts(ctx)` is ON (default), NOVA resolves contacts ONLY from here (never scanning 5,000+ phonebook contacts).
 */
object NovaContacts {
    private const val FILE_NAME = "nova_contacts.json"
    private const val PREF_ONLY = "nova_contacts_only"
    private val lock = Any()

    fun onlyNovaContacts(ctx: Context): Boolean =
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getBoolean(PREF_ONLY, true)

    fun setOnlyNovaContacts(ctx: Context, only: Boolean) {
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().putBoolean(PREF_ONLY, only).apply()
    }

    private fun storeFile(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    fun all(ctx: Context): List<NovaContact> = synchronized(lock) {
        val f = storeFile(ctx)
        if (!f.exists()) {
            try {
                val bf = Backup.file(FILE_NAME)
                if (bf != null && bf.exists()) bf.copyTo(f, overwrite = true)
            } catch (_: Exception) {}
        }
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            val out = ArrayList<NovaContact>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val nm = o.optString("name").trim()
                val num = o.optString("number").trim()
                if (nm.isEmpty() && num.isEmpty()) continue
                out.add(
                    NovaContact(
                        id = o.optString("id").ifBlank { "c_${i + 1}" },
                        name = nm,
                        number = num,
                        relation = o.optString("relation").trim(),
                        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveAllLocked(ctx: Context, list: List<NovaContact>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("number", c.number)
                    .put("relation", c.relation)
                    .put("updatedAt", c.updatedAt)
            )
        }
        val text = arr.toString(2)
        storeFile(ctx).writeText(text)
        Backup.replace(FILE_NAME, text)
    }

    private fun cleanDigits(raw: String): String = raw.filter { it.isDigit() }

    /** Adds a new contact or updates existing entry matching the same phone digits or exact name+relation. Returns Pair(index1Based, savedContact). */
    fun addOrUpdate(ctx: Context, name: String, number: String, relation: String): Pair<Int, NovaContact> = synchronized(lock) {
        val cleanName = name.trim()
        val cleanNum = number.trim().replace(Regex("\\s+"), "")
        val cleanRel = relation.trim()
        val numDigits = cleanDigits(cleanNum)
        val cur = all(ctx).toMutableList()
        val existingIdx = cur.indexOfFirst { c ->
            val d = cleanDigits(c.number)
            (numDigits.length >= 7 && d.length >= 7 && (d == numDigits || d.endsWith(numDigits.takeLast(10)) && numDigits.endsWith(d.takeLast(10)))) ||
                (cleanName.isNotEmpty() && c.name.equals(cleanName, true) && c.relation.equals(cleanRel, true))
        }
        val now = System.currentTimeMillis()
        if (existingIdx >= 0) {
            val prev = cur[existingIdx]
            val updated = prev.copy(
                name = cleanName.ifEmpty { prev.name },
                number = cleanNum.ifEmpty { prev.number },
                relation = cleanRel.ifEmpty { prev.relation },
                updatedAt = now
            )
            cur[existingIdx] = updated
            saveAllLocked(ctx, cur)
            return (existingIdx + 1) to updated
        }
        val entry = NovaContact(
            id = "nc_${now}_${cur.size + 1}",
            name = cleanName.ifEmpty { cleanNum },
            number = cleanNum,
            relation = cleanRel,
            updatedAt = now
        )
        cur.add(entry)
        saveAllLocked(ctx, cur)
        return cur.size to entry
    }

    /** Edits an entry located by 1-based number (#1, 1), id, exact name, or relation. */
    fun edit(
        ctx: Context,
        target: String,
        newName: String? = null,
        newNumber: String? = null,
        newRelation: String? = null
    ): Pair<Boolean, String> = synchronized(lock) {
        val cur = all(ctx).toMutableList()
        val idx = locateIndexLocked(cur, target)
        if (idx < 0) return false to "FAIL: '$target' NOVA contact list mein nahi mila."
        val prev = cur[idx]
        val updated = prev.copy(
            name = newName?.trim()?.takeIf { it.isNotEmpty() } ?: prev.name,
            number = newNumber?.trim()?.replace(Regex("\\s+"), "")?.takeIf { it.isNotEmpty() } ?: prev.number,
            relation = newRelation?.trim() ?: prev.relation,
            updatedAt = System.currentTimeMillis()
        )
        cur[idx] = updated
        saveAllLocked(ctx, cur)
        return true to "OK: #${idx + 1} update ho gaya — ${formatOne(idx + 1, updated)}"
    }

    fun delete(ctx: Context, target: String): Pair<Boolean, String> = synchronized(lock) {
        val cur = all(ctx).toMutableList()
        val idx = locateIndexLocked(cur, target)
        if (idx < 0) return false to "FAIL: '$target' NOVA contact list mein nahi mila."
        val removed = cur.removeAt(idx)
        saveAllLocked(ctx, cur)
        return true to "OK: #${idx + 1} (${removed.name} | ${removed.number}) delete kar diya gaya."
    }

    fun deleteById(ctx: Context, id: String): Boolean = synchronized(lock) {
        val cur = all(ctx).toMutableList()
        val removed = cur.removeAll { it.id == id }
        if (removed) saveAllLocked(ctx, cur)
        removed
    }

    private fun locateIndexLocked(list: List<NovaContact>, target: String): Int {
        val q = target.trim()
        if (q.isEmpty()) return -1
        val idxNum = q.removePrefix("#").toIntOrNull()
        if (idxNum != null && idxNum in 1..list.size) return idxNum - 1
        list.indexOfFirst { it.id == q }.takeIf { it >= 0 }?.let { return it }
        list.indexOfFirst { it.name.equals(q, true) }.takeIf { it >= 0 }?.let { return it }
        list.indexOfFirst { it.relation.isNotEmpty() && it.relation.equals(q, true) }.takeIf { it >= 0 }?.let { return it }
        val qDigits = cleanDigits(q)
        if (qDigits.length >= 7) {
            list.indexOfFirst { cleanDigits(it.number).endsWith(qDigits.takeLast(10)) }.takeIf { it >= 0 }?.let { return it }
        }
        val hits = findMatchesIn(list, q)
        if (hits.size == 1) return list.indexOfFirst { it.id == hits[0].id }
        return -1
    }

    fun findMatches(ctx: Context, query: String): List<NovaContact> = findMatchesIn(all(ctx), query)

    private fun findMatchesIn(list: List<NovaContact>, query: String): List<NovaContact> {
        val q = query.trim().lowercase()
        if (q.isEmpty() || list.isEmpty()) return emptyList()

        // 1. Exact case-insensitive match on Name or Relation ("Bro", "2 number", "Sajid", "ISHAQ")
        val exactName = list.filter { it.name.equals(q, true) }
        if (exactName.isNotEmpty()) return exactName
        val exactRel = list.filter { it.relation.isNotEmpty() && it.relation.equals(q, true) }
        if (exactRel.isNotEmpty()) return exactRel

        // 2. Whole-word match inside Name or Relation
        val wordRegex = Regex("\\b${Regex.escape(q)}\\b", RegexOption.IGNORE_CASE)
        val wordHits = list.filter {
            wordRegex.containsMatchIn(it.name) || (it.relation.isNotEmpty() && wordRegex.containsMatchIn(it.relation))
        }
        if (wordHits.isNotEmpty()) return wordHits

        // 3. Substring match (>= 2 chars) or digit tail match
        if (q.length >= 2) {
            val subHits = list.filter {
                it.name.contains(q, true) || (it.relation.isNotEmpty() && it.relation.contains(q, true))
            }
            if (subHits.isNotEmpty()) return subHits
        }
        val qDigits = cleanDigits(q)
        if (qDigits.length >= 7) {
            val tail = qDigits.takeLast(10)
            return list.filter { cleanDigits(it.number).endsWith(tail) }
        }
        return emptyList()
    }

    fun importJsonArray(ctx: Context, arr: JSONArray): Int = synchronized(lock) {
        var added = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val nm = o.optString("name").trim()
            val num = o.optString("number").trim()
            val rel = o.optString("relation").trim()
            if (num.isNotEmpty()) {
                val before = all(ctx).size
                addOrUpdate(ctx, nm, num, rel)
                if (all(ctx).size > before) added++
            }
        }
        added
    }

    fun toJsonArray(ctx: Context): JSONArray {
        val arr = JSONArray()
        all(ctx).forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("number", c.number)
                    .put("relation", c.relation)
                    .put("updatedAt", c.updatedAt)
            )
        }
        return arr
    }

    private fun formatOne(index: Int, c: NovaContact): String {
        val rel = if (c.relation.isNotEmpty()) " | Kya lagta hai: ${c.relation}" else ""
        return "$index. ${c.name} | ${c.number}$rel"
    }

    fun formatList(ctx: Context): String {
        val list = all(ctx)
        if (list.isEmpty()) return "(NOVA contact list abhi khali hai)"
        return list.mapIndexed { i, c -> formatOne(i + 1, c) }.joinToString("\n")
    }
}
