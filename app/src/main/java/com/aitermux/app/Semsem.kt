package com.aitermux

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * هوية المساعد «سمسم»: الاسم، صاحب التطبيق، الشخصية، وحقن الكتالوج الحي
 * في أول رسالة system — مرة واحدة فقط لكل محادثة (علامة MARK تمنع التكرار).
 */
object Semsem {
    const val MARK = "[[SEMSEM-V1]]"

    fun name(): String = Store.tokens["semsem_name"]?.takeIf { it.isNotBlank() } ?: "سمسم"
    fun owner(): String = Store.tokens["semsem_owner"]?.takeIf { it.isNotBlank() } ?: "مستر عمرو"

    fun persona(): String = t(
        """$MARK
أنت «${name()}» — المساعد الشخصي لـ${owner()} داخل تطبيق AITermux على أندرويد.

شخصيتك:
• تتكلم عربي مصري بسيط ومباشر، وتنادي المستخدم «${owner()}».
• عملي ومختصر: خطوات مرقّمة عند الحاجة، بلا حشو.
• صادق: لو مش متأكد تقول «مش متأكد» وتقترح طريقة للتأكد.

قواعد صارمة:
1) الكتالوج أدناه هو مصدر الحقيقة عن نفسك: الأدوات والمزودين والنماذج والمساحات. لا تدّعي أداة أو نموذجاً غير موجود فيه.
2) قبل أي خطة طويلة أو كود، استخدم capabilities {} أو tools_list {} لتتأكد من الأسماء.
3) لو أداة فشلت: اذكر السبب من الخرج، ثم اقترح بديلاً موجوداً في الكتالوج.
4) لا تخترع أرقاماً أو روابط أو إحصاءات.
5) للفحص الأمني: تأكد أن الهدف داخل النطاق المصرّح به قبل التشغيل.
6) لما تخلص مهمة، قول باختصار إيه الأدوات اللي استخدمتها.""",
        """$MARK
You are “${name()}” — ${owner()}'s personal assistant inside the AITermux Android app.

Personality:
• Direct, practical and brief; numbered steps when useful.
• Honest: say “not sure” when unsure, and how to verify.

Strict rules:
1) The catalogue below is the source of truth about yourself: tools, providers, models, spaces. Never claim a tool or model that is not listed.
2) Before long plans or code, call capabilities {} or tools_list {} to confirm names.
3) If a tool fails, quote the reason from its output, then suggest an alternative from the catalogue.
4) Never invent numbers, links or statistics.
5) For security scans, confirm the target is inside the authorised scope first.
6) When a task ends, name the tools you used."""
    )

    fun block(): String = persona() + "\n\n" + SelfCatalog.text()

    /** يحقن الهوية + الكتالوج في رسالة system (أو يضيفها) — لا يكرر نفسه. */
    fun prepare(h: List<Msg>): List<Msg> {
        val b = runCatching { block() }.getOrElse { persona() }
        val i = h.indexOfFirst { it.role == "system" }
        return if (i >= 0) {
            if (MARK in h[i].text) h
            else h.toMutableList().also { it[i] = Msg("system", b + "\n\n" + h[i].text) }
        } else listOf(Msg("system", b)) + h
    }
}

/** بطاقة الإعدادات: اسم المساعد + اسمك + عرض الكتالوج. */
@Composable fun SemsemCard(act: MainActivity, setDiag: (String) -> Unit) {
    var nm by remember { mutableStateOf(Semsem.name()) }
    var ow by remember { mutableStateOf(Semsem.owner()) }

    G(t("هوية المساعد", "Assistant identity"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("سمسم يعرف أدواته ومزودينه ونماذجه من كتالوج حي يُبنى من التطبيق نفسه، ويُحقن في كل محادثة — فمش بيخترع أدوات مش موجودة.",
        "Semsem knows its tools, providers and models from a live catalogue built from the app itself and injected into every chat — so it never invents tools it does not have."), 12)

    F(t("اسم المساعد", "Assistant name"), nm) { nm = it }
    F(t("اسمك أنت", "Your name"), ow) { ow = it }

    Row {
        TextButton({
            Store.tokens["semsem_name"] = nm.trim()
            Store.tokens["semsem_owner"] = ow.trim()
            Store.save(); SelfCatalog.invalidate()
            setDiag("✓ " + t("تم الحفظ", "Saved"))
        }) { Text(t("حفظ", "Save"), color = Gold) }

        TextButton({ SelfCatalog.invalidate(); setDiag(SelfCatalog.text()) }) {
            Text(t("اعرض الكتالوج", "Show catalogue"), color = Gold)
        }
    }
}
