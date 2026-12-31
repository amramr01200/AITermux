package com.aitermux

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Key guard: follows the saved API keys of every provider. When a key is exhausted (expired / quota / invalid) the
 * app already switches to your next saved key automatically (KeyPool). When every key is used up, this says so and
 * gives the provider's page to create a fresh key. The app deliberately does NOT auto-register accounts or mint keys
 * at providers — that is against their terms of service.
 */
fun keyGuardReport(): String {
    val out = mutableListOf<String>()
    for (p in Store.provs) {
        val ks = KeyPool.all(p)
        if (ks.isEmpty() || p.url.startsWith("termux:")) continue
        val cool = ks.count { KeyPool.isCool(p, it) }
        val state = when {
            cool == 0 -> t("سليمة", "healthy")
            cool < ks.size -> t("بعض المفاتيح مستنفدة", "some keys exhausted") + " ($cool/" + ks.size + ")"
            else -> t("⚠ كل المفاتيح مستنفدة — أنشئ مفتاحاً جديداً", "⚠ all keys exhausted — create a new one")
        }
        val link = Health.linkFor(p, "")
        out.add(p.name + ": " + ks.size + " " + t("مفتاح", "key(s)") + " — " + state + (if (link.isNotBlank() && cool > 0) "\n   " + link else ""))
    }
    return out.joinToString("\n").ifBlank { t("لا توجد مفاتيح محفوظة بعد", "No saved keys yet") }
}

/** One notification per provider when all its keys are cooling (at most once every 6 hours). */
fun notifyExpiredKeys(act: MainActivity) {
    val now = System.currentTimeMillis()
    val sent = runCatching { org.json.JSONObject(Store.tokens["kg_sent"] ?: "{}") }.getOrElse { org.json.JSONObject() }
    var changed = false
    for (p in Store.provs) {
        val ks = KeyPool.all(p)
        if (ks.isEmpty() || p.url.startsWith("termux:")) continue
        if (!ks.all { KeyPool.isCool(p, it) }) continue
        if (now - sent.optLong(p.id) < 6 * 3600_000L) continue
        Notif.ready(act.applicationContext,
            t("مفاتيح ", "Keys of ") + p.name + t(" استُنفدت. أنشئ مفتاحاً جديداً من: ", " are exhausted. Create a new key at: ") + Health.linkFor(p, ""),
            t("مراقب المفاتيح", "Key guard"))
        sent.put(p.id, now)
        changed = true
    }
    if (changed) { Store.tokens["kg_sent"] = sent.toString(); Store.save() }
}

/** Settings card for the key guard. */
@Composable fun KeyGuardCard(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("مراقب المفاتيح", "Key guard"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("يتابع التطبيق مفاتيحك المحفوظة لكل مزود: إن استُنفد مفتاح (انتهت صلاحيته أو حصته) ينتقل تلقائياً إلى المفتاح الإضافي المحفوظ لديك، وإن نفدت كلها ينبّهك برسالة ويعطيك رابط صفحة إنشاء مفتاح جديد. لا ينشئ التطبيق حسابات أو مفاتيح عند المزودين تلقائياً لأن ذلك يخالف شروط استخدامهم.",
        "The app watches your saved keys per provider: when one runs out (expired or quota) it moves to your next saved key automatically; when all are used up it notifies you and gives the provider's page to create a fresh key. It does not auto-create provider accounts or keys, as that violates their terms."), 12)
    Row {
        TextButton({ setDiag(keyGuardReport()) }) { Text(t("فحص الحالة", "Check status"), color = Gold) }
        TextButton({ Store.appScope.launch { notifyExpiredKeys(act); setDiag(t("تم الفحص؛ إن كان مفتاح مستنفداً ستجد إشعاراً.", "Checked; if a key is exhausted you get a notification.")) } }) { Text(t("إرسال تنبيه إن لزم", "Notify if needed"), color = Gold) }
    }
}
