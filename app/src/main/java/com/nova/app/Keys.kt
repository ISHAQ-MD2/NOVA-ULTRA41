package com.nova.app

import android.content.Context

/**
 * Shared NOVA Gemini API keys + Per-Agent API keys (Agents 1..16).
 * - Har agent ki apni custom API key ho sakti hai (`agent_key_1` .. `agent_key_16`).
 * - Agar kisi agent ki apni key khali ho to wo AUTO-fallback se NOVA ki shared Main / 2nd key use karta hai.
 * - `Keys.withAgent(agentId) { ... }` active execution thread ke dauran usi agent ki API key bind karta hai
 *   (jaise Agent 11 WhatsApp kaam karte waqt Agent 11 ki apni key use karega, aur limit par shared pool par fallback).
 */
object Keys {
    @Volatile private var idx = 0
    private val activeAgentTL = ThreadLocal<Int?>()

    private fun p(ctx: Context) = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)

    fun currentAgentId(): Int? = activeAgentTL.get()

    fun setCurrentAgentId(id: Int?) {
        if (id == null) activeAgentTL.remove() else activeAgentTL.set(id)
    }

    inline fun <T> withAgent(agentId: Int, block: () -> T): T {
        val prev = currentAgentId()
        setCurrentAgentId(agentId)
        return try {
            block()
        } finally {
            setCurrentAgentId(prev)
        }
    }

    /** Shared NOVA pool keys ("k" primary + "k2" 2nd fallback). */
    fun allShared(ctx: Context): List<String> {
        val a = Crypto.dec(p(ctx).getString("k", "") ?: "").trim()
        val b = Crypto.dec(p(ctx).getString("k2", "") ?: "").trim()
        return listOf(a, b).filter { it.isNotBlank() }.distinct()
    }

    /** All usable shared keys (falls back to any saved agent key if primary/2nd were left blank). */
    fun all(ctx: Context): List<String> {
        val shared = allShared(ctx)
        if (shared.isNotEmpty()) return shared
        val fallback = (1..NovaAgents.ALL.size).mapNotNull { id ->
            customAgentKey(ctx, id).takeIf { it.isNotBlank() }
        }.distinct()
        return fallback
    }

    fun hasSecond(ctx: Context) = Crypto.dec(p(ctx).getString("k2", "") ?: "").isNotBlank()

    fun saveSecond(ctx: Context, key: String) {
        p(ctx).edit().putString("k2", if (key.isBlank()) "" else Crypto.enc(key.trim())).apply()
    }

    fun savePrimary(ctx: Context, key: String) {
        p(ctx).edit().putString("k", if (key.isBlank()) "" else Crypto.enc(key.trim())).apply()
    }

    /** Active shared key (ignoring current ThreadLocal agent override). */
    fun activeShared(ctx: Context): String {
        val l = all(ctx)
        return if (l.isEmpty()) "" else l[idx.coerceIn(0, l.size - 1)]
    }

    /** Active key for current thread: if inside an agent scope, returns that agent's own key (or auto-fallback). */
    fun active(ctx: Context): String {
        val aid = activeAgentTL.get()
        if (aid != null) return forAgent(ctx, aid)
        return activeShared(ctx)
    }

    /** Ordered key list for current thread (agent's own key FIRST if in agent scope, then shared fallback pool). */
    fun activePool(ctx: Context): List<String> {
        val aid = activeAgentTL.get()
        return if (aid != null) allForAgent(ctx, aid) else all(ctx)
    }

    /** Ordered keys for a specific agent: custom key first (if any), followed by shared NOVA keys. */
    fun allForAgent(ctx: Context, agentId: Int): List<String> {
        val custom = customAgentKey(ctx, agentId)
        val shared = allShared(ctx)
        val combined = buildList {
            if (custom.isNotBlank()) add(custom)
            addAll(shared)
        }.distinct()
        return if (combined.isNotEmpty()) combined else all(ctx)
    }

    /** Rotate to next available key on 429/403 quota errors. */
    @Synchronized fun rotate(ctx: Context): String? {
        val aid = activeAgentTL.get()
        if (aid != null) {
            val pool = allForAgent(ctx, aid)
            if (pool.size < 2) return null
            idx = (idx + 1) % pool.size
            WallBus.pushFeed("KEY", "AG#$aid fallback key badli (limit/quota)")
            return pool[idx]
        }
        val l = all(ctx)
        if (l.size < 2) return null
        idx = (idx + 1) % l.size
        WallBus.pushFeed("KEY", "API key badli (limit/quota)")
        return l[idx]
    }

    /** Raw custom key set specifically for this agent (empty = Auto NOVA shared key). */
    fun customAgentKey(ctx: Context, agentId: Int): String =
        Crypto.dec(p(ctx).getString("agent_key_$agentId", "") ?: "").trim()

    /** Effective key for agent: custom own key if configured, else auto-uses NOVA's shared main key. */
    fun forAgent(ctx: Context, agentId: Int): String {
        val custom = customAgentKey(ctx, agentId)
        return custom.ifBlank { activeShared(ctx) }
    }

    fun hasCustomAgentKey(ctx: Context, agentId: Int): Boolean =
        customAgentKey(ctx, agentId).isNotBlank()

    fun saveForAgent(ctx: Context, agentId: Int, key: String) {
        val clean = key.trim()
        p(ctx).edit().putString("agent_key_$agentId", if (clean.isEmpty()) "" else Crypto.enc(clean)).apply()
        if (clean.isNotEmpty() && allShared(ctx).isEmpty()) {
            savePrimary(ctx, clean)
        }
    }

    fun saveAllAgentKeys(ctx: Context, keysById: Map<Int, String>) {
        val ed = p(ctx).edit()
        var firstNonEmpty = ""
        for (sp in NovaAgents.ALL) {
            val clean = keysById[sp.id]?.trim().orEmpty()
            if (clean.isNotEmpty() && firstNonEmpty.isEmpty()) firstNonEmpty = clean
            ed.putString("agent_key_${sp.id}", if (clean.isEmpty()) "" else Crypto.enc(clean))
        }
        ed.apply()
        if (firstNonEmpty.isNotEmpty() && allShared(ctx).isEmpty()) {
            savePrimary(ctx, firstNonEmpty)
        }
    }

    fun clearAllCustomAgentKeys(ctx: Context) {
        val ed = p(ctx).edit()
        for (sp in NovaAgents.ALL) {
            ed.remove("agent_key_${sp.id}")
        }
        ed.apply()
    }

    /** Parses bulk pasted text (1 key per line, comma or whitespace separated) and assigns sequentially to Agents 1..16. */
    fun parseBulkKeys(rawText: String): List<String> =
        rawText.split('\n', '\r', ',', ';', ' ', '\t')
            .map { it.trim().trim('"', '\'') }
            .filter { it.length >= 12 }
            .take(NovaAgents.ALL.size)

    fun customAgentCount(ctx: Context): Int =
        NovaAgents.ALL.count { hasCustomAgentKey(ctx, it.id) }

    fun masked(key: String): String {
        val k = key.trim()
        if (k.isEmpty()) return "Missing"
        if (k.length <= 10) return "****${k.takeLast(3)}"
        return "${k.take(4)}...${k.takeLast(4)}"
    }

    fun githubToken(ctx: Context): String =
        Crypto.dec(p(ctx).getString("gh_token", "") ?: "").trim()

    fun saveGithubToken(ctx: Context, token: String) {
        p(ctx).edit().putString("gh_token", if (token.isBlank()) "" else Crypto.enc(token.trim())).apply()
    }
}
