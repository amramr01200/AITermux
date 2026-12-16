package com.aitermux

/** Rotates among a provider's keys (its main key + any extra ones) when one hits quota, payment, or an invalid-key error.
 * Works for any plain HTTP provider (not local servers, not Termux/CLI-driven providers). */
object KeyPool {
    /** All keys for a provider, main key first, duplicates removed. */
    fun all(p: Prov): List<String> = (listOf(p.key) + (Store.extraKeys[p.id] ?: emptyList())).filter { it.isNotBlank() }.distinct()

    fun add(p: Prov, key: String) {
        val k = key.trim()
        if (k.isBlank() || k == p.key || (Store.extraKeys[p.id]?.contains(k) == true)) return
        Store.extraKeys.getOrPut(p.id) { mutableListOf() }.add(k)
        Store.save()
    }

    fun remove(p: Prov, key: String) {
        Store.extraKeys[p.id]?.remove(key)
        Store.save()
    }

    private fun ck(p: Prov, key: String) = p.id + "|" + key.takeLast(10)

    fun isCool(p: Prov, key: String): Boolean = (Store.keyCooldown[ck(p, key)] ?: 0L) > System.currentTimeMillis()

    fun markBad(p: Prov, key: String, msg: String) {
        val kind = Health.kindOf(msg)
        if (kind !in setOf("purchase", "quota", "key")) return
        Store.keyCooldown[ck(p, key)] = System.currentTimeMillis() + Health.cooldown(kind)
        Store.save()
    }

    fun markGood(p: Prov, key: String) { Store.keyCooldown.remove(ck(p, key)); Store.save() }

    /** Keys to try this call, starting after the last one used (round robin), ready ones first. */
    fun order(p: Prov): List<String> {
        val ks = all(p)
        if (ks.size <= 1) return ks
        val start = (Store.keyTurn[p.id] ?: 0) % ks.size
        val rotated = (0 until ks.size).map { ks[(start + it) % ks.size] }
        return rotated.sortedBy { if (isCool(p, it)) 1 else 0 }
    }

    fun advance(p: Prov) { Store.keyTurn[p.id] = ((Store.keyTurn[p.id] ?: 0) + 1); Store.save() }
}
