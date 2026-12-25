package com.aitermux

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

data class Perm(val label: String, val manifest: String, val why: String)

fun assistantPerms(): List<Perm> = listOfNotNull(
    Perm(t("الميكروفون", "Microphone"), Manifest.permission.RECORD_AUDIO, t("للتحدث مع المساعد ومحادثته الصوتية", "To talk to the assistant and its voice conversation")),
    Perm(t("الكاميرا", "Camera"), Manifest.permission.CAMERA, t("لالتقاط صور لإرسالها في الدردشة", "To take photos to send in chat")),
    if (Build.VERSION.SDK_INT >= 33) Perm(t("الإشعارات", "Notifications"), Manifest.permission.POST_NOTIFICATIONS, t("ليعلمك المساعد عندما يحتاج موافقتك أو عند جاهزية الرد", "So the assistant can tell you when it needs your approval or a reply is ready")) else null
)

/** Settings card: checks each Android permission the assistant needs and lets the owner grant whichever is missing,
 * plus the two Termux-side and system-side steps that aren't ordinary runtime permissions. */
@Composable fun PermissionsCard(act: MainActivity) {
    var tick by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    fun granted(p: String) = ContextCompat.checkSelfPermission(act, p) == PackageManager.PERMISSION_GRANTED
    val missing = remember(tick) { assistantPerms().filter { !granted(it.manifest) } }

    G(t("الصلاحيات", "Permissions"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("كي يعمل المساعد الذكي بكامل طاقته (يسمع ويتكلم ويرى ويشغّل Termux ويتحكم بالهاتف)، يحتاج هذه الصلاحيات.", "For the smart assistant to work at full power (hearing, speaking, seeing, running Termux, and controlling the phone), it needs these."), 12)
    assistantPerms().forEach { p -> G((if (granted(p.manifest)) "✓ " else "✗ ") + p.label + " — " + p.why, 13, color = if (granted(p.manifest)) Gold else Color.White) }
    if (missing.isNotEmpty()) GBtn(t("منح الصلاحيات الناقصة", "Grant missing permissions"), Modifier.padding(top = 4.dp)) { ask.launch(missing.map { it.manifest }.toTypedArray()) }
    GBtn(t("إعدادات التطبيق (لو رفضتَ صلاحية نهائياً)", "App settings (if you permanently denied one)"), Modifier.padding(top = 4.dp)) {
        act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + act.packageName)))
    }
    G("—", 12)
    G(t("Termux: فعّل «السماح بتطبيقات خارجية» مرة واحدة", "Termux: enable “Allow external apps” once"), 13)
    GBtn(t("نسخ أمر التفعيل", "Copy the enable command"), Modifier.padding(top = 2.dp)) {
        copy(act, "mkdir -p ~/.termux && echo \"allow-external-apps=true\" >> ~/.termux/termux.properties && termux-reload-settings")
    }
    G(t("المتحكم الصوتي: خدمة إمكانية الوصول تُفعَّل من إعدادات أندرويد (زر في شاشة المتحكم الصوتي).", "Voice controller: the accessibility service is enabled from Android Settings (button in the Voice controller screen)."), 13)
}
