package com.aitermux

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * تجديد المفاتيح: لم يبق أي تخمين لـ endpoints. المنطق الآن:
 * 1) نداء حقيقي صغير لمعرفة إن كان المفتاح ميتاً.
 * 2) إن وُجد مفتاح احتياطي محفوظ → تدوير فوري بلا أي تدخل.
 * 3) وإلا: تجهيز حساب على بريد مؤقت + فتح صفحة المفاتيح الرسمية داخل التطبيق،
 *    والتطبيق يلتقط المفتاح الجديد من الصفحة ويحفظه (RenewFlow).
 */
object TokenRenewer {

    suspend fun renewProviderKey(act: MainActivity, provider: Prov): String = withContext(Dispatchers.IO) {
        runCatching { RenewFlow.renew(act, provider) }.getOrElse { "error: " + (it.message ?: "renewal failed") }
    }

    suspend fun checkAndRenewAll(act: MainActivity): String = withContext(Dispatchers.IO) {
        runCatching { RenewFlow.renewAll(act) }.getOrElse { "error: " + (it.message ?: "check failed") }
    }
}

@Composable fun TokenRenewerCard(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("تجديد المفاتيح تلقائياً", "Auto key renewal"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("يختبر المفتاح بنداء حقيقي، ثم ينتقل لمفتاح احتياطي محفوظ إن وُجد، وإلا يجهّز حساباً على بريد مؤقت ويفتح صفحة المفاتيح الرسمية لالتقاط المفتاح الجديد تلقائياً.",
        "Tests the key with a real call, then switches to a stored spare key, otherwise prepares an account on a throwaway address and opens the provider's keys page to capture the new key automatically."), 12)
    Row {
        TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ فحص المفاتيح وتجديدها…", "Checking and renewing keys…"))
                setDiag(TokenRenewer.checkAndRenewAll(act))
            }
        }) { Text(t("فحص وتجديد الكل", "Check & Renew All"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(KeyVault.report()) } }) { Text(t("صحة المفاتيح", "Key health"), color = Gold) }
    }
}
