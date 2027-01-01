package com.aitermux

import kotlinx.coroutines.delay

/**
 * واجهة صندوق واحدة فوق المصادر الثلاثة: instanttempemail، مهمل، Guerrilla Mail.
 * المساعد ينادي newAddress / inbox / waitForCode ولا يحتاج أن يعرف أي مصدر رد.
 */
object MailHub {

    fun address(): String = listOf(
        Mail3.address.value, TempMail.address.value, gmAddress(),
        Store.tokens["ite_address"] ?: "", Store.tokens["mail_address"] ?: ""
    ).firstOrNull { it.isNotBlank() && "@" in it } ?: ""

    fun active(): String = when {
        Mail3.address.value.isNotBlank() -> "instanttempemail"
        TempMail.address.value.isNotBlank() -> "mohmol"
        gmAddress().isNotBlank() -> "guerrilla"
        else -> ""
    }

    suspend fun newAddress(): String {
        if (gmAddress().isBlank()) {
            val r = runCatching { gmNew() }.getOrElse { "" }
            if (gmAddress().isNotBlank()) return "✓ guerrilla: " + gmAddress() + "\n" + r.take(120)
            return "✗ " + t("تعذّر إنشاء عنوان. افتح صفحة instanttempemail أو مهمل من الكرت.", "Could not create an address. Open the instanttempemail or mohmol page from the card.")
        }
        return "✓ guerrilla: " + gmAddress()
    }

    suspend fun inbox(): String {
        val out = StringBuilder()
        if (Mail3.pageText.value.isNotBlank()) out.append("── instanttempemail ──\n").append(Mail3.summary()).append("\n")
        if (TempMail.pageText.value.isNotBlank()) out.append("── mohmol ──\n").append(TempMail.summary()).append("\n")
        if (gmSid().isNotBlank()) out.append("── guerrilla ──\n").append(runCatching { gmInbox() }.getOrElse { "✗ " + (it.message ?: "") })
        return out.toString().ifBlank { t("لا صندوق مفتوح بعد.", "No inbox open yet.") }
    }

    private fun pageText() = Mail3.pageText.value + "\n" + TempMail.pageText.value

    /** ينتظر رسالة تطابق [pattern] (افتراضياً أي كود 4-8 أرقام) ويرجع الكود أو رابط التأكيد. */
    suspend fun waitForCode(pattern: String = "", timeoutSec: Int = 90): String {
        val rx = if (pattern.isBlank()) Regex("\\b\\d{4,8}\\b") else Regex(pattern)
        val linkRx = Regex("https?://[^\\s\"'<>)\\]]*(verify|confirm|token=)[^\\s\"'<>)\\]]*")
        val end = System.currentTimeMillis() + timeoutSec.coerceIn(10, 600) * 1000L
        var last = ""
        while (System.currentTimeMillis() < end) {
            val text = pageText()
            if (text.isNotBlank() && text != last) {
                last = text
                rx.find(text)?.let { return "✓ " + it.value }
                linkRx.find(text)?.let { return "✓ link: " + it.value }
            }
            if (gmSid().isNotBlank()) {
                val g = runCatching { gmInbox() }.getOrElse { "" }
                if (g.isNotBlank() && "لا رسائل" !in g) {
                    rx.find(g)?.let { return "✓ " + it.value }
                    linkRx.find(g)?.let { return "✓ link: " + it.value }
                }
            }
            delay(3000)
        }
        return "✗ " + t("لم تصل رسالة خلال ", "No matching mail within ") + timeoutSec + t(" ثانية", "s")
    }
}
