package com.aitermux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** صحة المفاتيح الحقيقية: أي مزود ميت، ولماذا، وما العمل — مع تدوير المفاتيح وحفظ الحسابات. */
object KeyVault {

    private val DEAD = Regex("(?i)(401|403|invalid api key|incorrect api key|unauthorized|expired|quota|insufficient|payment|credit|429)")

    fun looksDead(msg: String): Boolean = DEAD.containsMatchIn(msg)

    fun saveAccount(pid: String, email: String, pass: String) {
        Store.tokens["acc_" + pid + "_email"] = email
        Store.tokens["acc_" + pid + "_pass"] = pass
        Store.save()
    }

    fun account(pid: String): Pair<String, String> =
        (Store.tokens["acc_" + pid + "_email"] ?: "") to (Store.tokens["acc_" + pid + "_pass"] ?: "")

    fun keys(p: Prov): List<String> = (listOf(p.key) + (Store.extraKeys[p.id] ?: emptyList())).filter { it.isNotBlank() }.distinct()

    /** ينقل المزود إلى مفتاحه الاحتياطي التالي. */
    fun rotate(p: Prov): String {
        val ks = keys(p)
        if (ks.size < 2) return "✗ " + p.name + ": " + t("لا مفتاح بديل محفوظ. أضف مفتاحاً ثانياً في المكتبة.", "no spare key stored. Add a second key in My library.")
        val i = Store.provs.indexOfFirst { it.id == p.id }
        if (i < 0) return "✗ " + t("المزود غير موجود", "provider not found")
        val cur = Store.provs[i].key
        val next = ks[(ks.indexOf(cur) + 1) % ks.size]
        Store.provs[i] = Store.provs[i].copy(key = next)
        Store.bad.keys.filter { it.startsWith(p.id + "|") }.forEach { Store.bad.remove(it) }
        Store.save()
        return "✓ " + p.name + ": " + t("انتقل إلى مفتاح آخر (", "switched to another key (") + next.take(6) + "…)"
    }

    /** نداء حقيقي صغير لكل مزود لإثبات أن مفتاحه يعمل. */
    suspend fun probe(p: Prov): String = withContext(Dispatchers.IO) {
        val m = p.models.firstOrNull { !Api.NON_CHAT.containsMatchIn(it) } ?: return@withContext "– " + p.name + ": " + t("لا نماذج", "no models")
        val res = runCatching { Api.chat(p, m, listOf(Msg("user", "ping")), emptyList()) }
        if (res.isSuccess) {
            Store.okAt[p.id + "|" + m] = System.currentTimeMillis()
            Store.bad.remove(p.id + "|" + m)
            Store.provState.remove(p.id)
            Store.save()
            "✓ " + p.name
        } else {
            val msg = res.exceptionOrNull()?.message ?: ""
            Store.bad[p.id + "|" + m] = msg.take(200)
            Store.save()
            "✗ " + p.name + ": " + msg.take(120)
        }
    }

    suspend fun report(): String = withContext(Dispatchers.IO) {
        if (Store.provs.isEmpty()) return@withContext t("لا مزودين بعد", "No providers yet")
        val sb = StringBuilder()
        var noKey = 0
        for (p in Store.provs.toList()) {
            val ks = keys(p)
            val ok = p.models.count { Store.okAt.containsKey(p.id + "|" + it) }
            val bad = Store.bad.filterKeys { it.startsWith(p.id + "|") }.size
            val st = Store.provState[p.id]
            if (ks.isEmpty() && p.kind !in setOf("opencode", "claudecode", "kilo", "termux", "ollama")) noKey++
            sb.append(if (bad > 0 && ok == 0) "✗ " else if (ok > 0) "✓ " else "• ").append(p.name)
                .append(" | ").append(t("مفاتيح: ", "keys: ")).append(ks.size)
                .append(" | ").append(t("ناجحة: ", "working: ")).append(ok)
                .append(" | ").append(if (st == null) "—" else Health.label(st.substringBefore('|'))).append("\n")
        }
        sb.append("\n").append(t("مزودون بلا مفتاح: ", "providers without a key: ")).append(noKey)
        sb.toString()
    }
}
