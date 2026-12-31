package com.aitermux

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import java.io.File
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.ZipFile

/**
 * On-device APK review (static analysis, the code is never executed): parses the binary AndroidManifest,
 * reads the signing certificate, digs strings out of classes*.dex and reports weaknesses by severity
 * (debuggable build, exported components, cleartext traffic, weak crypto, embedded keys, http endpoints).
 * For the owner's own apps or apps the owner is authorised to review.
 */

data class ApkIssue(val sev: String, val title: String, val detail: String)

fun apkDir(act: MainActivity): File = File(act.filesDir, "scan").also { it.mkdirs() }

/** Copies a picked APK (content:// URI) into the app's scan folder so the analyzer can read it. */
suspend fun apkImport(act: MainActivity, uri: Uri): String = withContext(Dispatchers.IO) {
    runCatching {
        val raw = (uri.lastPathSegment ?: "app.apk").substringAfterLast('/').substringAfterLast(':').ifBlank { "app.apk" }
        val name = (if (raw.endsWith(".apk", true)) raw else raw + ".apk").replace(Regex("[^A-Za-z0-9._-]"), "_")
        val out = File(apkDir(act), name)
        act.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
            ?: return@runCatching "error: cannot open the picked file"
        "✓ " + t("استُورد: ", "Imported: ") + out.name + " (" + (out.length() / 1024) + " KB) — " + t("المسار للنموذج: ", "path for the model: ") + "~/scan/" + out.name
    }.getOrElse { "error: " + (it.message ?: "") }
}

private class AxLe(val b: ByteArray) {
    fun u8(i: Int) = b[i].toInt() and 0xFF
    fun i16(i: Int) = u8(i) or (u8(i + 1) shl 8)
    fun u32(i: Int) = u8(i) or (u8(i + 1) shl 8) or (u8(i + 2) shl 16) or (u8(i + 3) shl 24)
}

private fun axStrings(b: ByteArray, c: Int): List<String> {
    val le = AxLe(b)
    val count = le.u32(c + 8)
    val flags = le.u32(c + 16)
    val stringsStart = le.u32(c + 20)
    val headerSize = le.i16(c + 2)
    val base = c + stringsStart
    val out = ArrayList<String>(if (count in 0..200000) count else 0)
    for (i in 0 until count) {
        val off = base + le.u32(c + headerSize + i * 4)
        if (off < 0 || off >= b.size) { out.add(""); continue }
        if (flags and 0x100 != 0) {
            var p = off
            var len = le.u8(p); p += 1
            if (len and 0x80 != 0) { len = ((len and 0x7F) shl 8) or le.u8(p); p += 1 }
            var blen = le.u8(p); p += 1
            if (blen and 0x80 != 0) { blen = ((blen and 0x7F) shl 8) or le.u8(p); p += 1 }
            out.add(if (p + blen <= b.size && blen >= 0) String(b, p, blen, Charsets.UTF_8) else "")
        } else {
            var p = off
            var len = le.i16(p); p += 2
            if (len and 0x8000 != 0) { len = ((len and 0x7FFF) shl 16) or le.i16(p); p += 2 }
            val units = minOf(len, (b.size - p) / 2).coerceAtLeast(0)
            val sb = StringBuilder(units)
            for (k in 0 until units) sb.append((le.u8(p + k * 2) or (le.u8(p + k * 2 + 1) shl 8)).toChar())
            out.add(sb.toString())
        }
    }
    return out
}

/** Parses a compiled (binary) AndroidManifest into (tag, attributes) pairs. */
private fun axmlElements(b: ByteArray): List<Pair<String, Map<String, String>>> {
    val le = AxLe(b)
    val out = ArrayList<Pair<String, Map<String, String>>>()
    if (b.size < 8 || le.i16(0) != 0x0003) return out
    var strings: List<String> = emptyList()
    var pos = le.i16(2)
    var guard = 0
    while (pos + 8 <= b.size && guard++ < 200000) {
        val type = le.i16(pos)
        val size = le.u32(pos + 4)
        if (size <= 0) break
        if (type == 0x0001) strings = axStrings(b, pos)
        else if (type == 0x0102 && pos + 30 <= b.size) {
            val nameIdx = le.u32(pos + 20)
            val attrStart = le.i16(pos + 24)
            val attrSize = le.i16(pos + 26)
            val attrCount = le.i16(pos + 28)
            val attrs = LinkedHashMap<String, String>()
            for (a in 0 until attrCount) {
                val ap = pos + 16 + attrStart + a * attrSize
                if (ap + 20 > b.size) break
                val ni = le.u32(ap + 4)
                val rawVal = le.u32(ap + 8)
                val dType = le.u8(ap + 15)
                val data = le.u32(ap + 16)
                val key = strings.getOrNull(ni) ?: continue
                attrs[key] = when (dType) {
                    0x03 -> strings.getOrNull(data) ?: ""
                    0x12 -> if (data != 0) "true" else "false"
                    0x10 -> data.toString()
                    0x11 -> "0x" + Integer.toHexString(data)
                    else -> strings.getOrNull(rawVal) ?: ""
                }
            }
            out.add((strings.getOrNull(nameIdx) ?: "?") to attrs)
        }
        pos += size
    }
    return out
}

private fun axPushStrings(b: ByteArray, out: MutableSet<String>, cap: Int) {
    val sb = StringBuilder()
    for (i in 0 until b.size) {
        val c = b[i].toInt() and 0xFF
        if (c in 0x20..0x7E) sb.append(c.toChar()) else {
            if (sb.length >= 6) out.add(sb.toString())
            sb.setLength(0)
        }
        if (out.size >= cap) return
    }
    if (sb.length >= 6) out.add(sb.toString())
}

private val DANGEROUS = setOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO", "android.permission.READ_SMS",
    "android.permission.SEND_SMS", "android.permission.RECEIVE_SMS", "android.permission.READ_CONTACTS", "android.permission.READ_CALL_LOG",
    "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION",
    "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE", "android.permission.MANAGE_EXTERNAL_STORAGE",
    "android.permission.READ_PHONE_STATE", "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO",
    "android.permission.POST_NOTIFICATIONS", "android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.SYSTEM_ALERT_WINDOW",
    "android.permission.QUERY_ALL_PACKAGES", "android.permission.BIND_ACCESSIBILITY_SERVICE")

/** Static review of one APK file; returns a readable report. */
fun analyzeApk(file: File): String {
    if (!file.exists() || !file.canRead()) return "error: cannot read " + file.name
    val sb = StringBuilder()
    val issues = ArrayList<ApkIssue>()
    var pkg = "?"; var verName = ""; var verCode = ""; var minSdk = ""; var targetSdk = ""
    val perms = ArrayList<String>()
    val exportedList = ArrayList<String>()
    val compLines = ArrayList<String>()
    var sigInfo = "(no signature file found)"
    val dex = LinkedHashSet<String>()
    val abis = LinkedHashSet<String>()
    var appDebuggable = false; var appBackup = false; var appClear = false; var appNetSec = false
    try {
        ZipFile(file).use { z ->
            val entries = java.util.Collections.list(z.entries())
            entries.forEach { e ->
                val n = e.name
                if (Regex("^classes\\d*\\.dex$").matches(n)) dex.add(n)
                if (n.startsWith("lib/")) abis.add(n.split('/').getOrElse(1) { "?" })
            }
            val man = z.getEntry("AndroidManifest.xml")?.let { e -> z.getInputStream(e).use { it.readBytes() } }
            val els = if (man != null) axmlElements(man) else emptyList()
            for ((tag, a) in els) {
                when (tag) {
                    "manifest" -> { pkg = a["package"] ?: pkg; verName = a["versionName"] ?: verName; verCode = a["versionCode"] ?: verCode }
                    "uses-sdk" -> { minSdk = a["minSdkVersion"] ?: minSdk; targetSdk = a["targetSdkVersion"] ?: targetSdk }
                    "application" -> {
                        appDebuggable = a["debuggable"] == "true"
                        appBackup = a["allowBackup"] == "true"
                        appClear = a["usesCleartextTraffic"] == "true"
                        appNetSec = a["networkSecurityConfig"] != null
                    }
                    "uses-permission", "uses-permission-sdk-23" -> a["name"]?.let { perms.add(it) }
                    "activity", "activity-alias", "service", "receiver", "provider" -> {
                        val nm = a["name"] ?: "?"
                        val exp = a["exported"]
                        val perm = a["permission"]
                        compLines.add("$tag $nm (exported=${exp ?: "default"}, permission=${perm ?: "-"})")
                        if (exp == "true") exportedList.add("$tag $nm" + (if (perm == null) " — " + t("بلا إذن", "no permission") else " — permission: $perm"))
                        if (tag == "provider" && exp == "true" && a["grantUriPermissions"] == "true")
                            issues.add(ApkIssue("HIGH", "مزوّد محتوى مصدَّر مع grantUriPermissions: $nm", "Provider is exported and grants URI permissions — test for path traversal / data exposure via content:// URIs against your own build."))
                    }
                }
            }
            // signing certificate
            val certEntry = entries.firstOrNull { it.name.startsWith("META-INF/") && (it.name.endsWith(".RSA", true) || it.name.endsWith(".DSA", true) || it.name.endsWith(".EC", true)) }
            if (certEntry != null) runCatching {
                val cf = CertificateFactory.getInstance("X.509")
                val x = z.getInputStream(certEntry).use { cf.generateCertificate(it) as X509Certificate }
                sigInfo = x.subjectDN.name + "\n" + t("الخوارزمية: ", "algorithm: ") + x.sigAlgName + " · " + t("صالحة حتى: ", "valid until: ") + x.notAfter.toString().take(16)
                if (x.subjectDN.name.contains("Android Debug", true))
                    issues.add(ApkIssue("MEDIUM", t("موقَّع بشهادة التصحيح (Android Debug)", "signed with the Android Debug certificate"), t("الشهادة تطويرية لا تُنشر بها نسخ الإنتاج؛ ولأن المفتاح عام يمكن تزوير تحديثات/تطبيقات بنفس التوقيع في اختبارك.", "A debug certificate must never ship; its key is public, so anyone can sign updates/other apps with the same identity in a test.")))
                if (x.sigAlgName.contains("SHA1", true) || x.sigAlgName.contains("MD5", true))
                    issues.add(ApkIssue("MEDIUM", t("خوارزمية توقيع ضعيفة: ", "weak signature algorithm: ") + x.sigAlgName, t("SHA-1/MD5 للشهادات قديمة ومهاجمات التصادم ممكنة نظرياً؛ أعد التوقيع بـ SHA-256.", "SHA-1/MD5 certificates are deprecated; re-sign with SHA-256.")))
            }.onFailure { sigInfo = t("تعذّرت قراءة الشهادة: ", "could not parse the certificate: ") + (it.message ?: "") }
            // dex strings
            val strs = LinkedHashSet<String>()
            for (d in dex) entries.firstOrNull { it.name == d }?.let { e ->
                runCatching { z.getInputStream(e).use { axPushStrings(it.readBytes(), strs, 45000) } }
            }
            val urlRx = Regex("https?://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]{4,}")
            var http = 0; var https = 0; val httpSample = ArrayList<String>()
            for (s in strs) {
                val m = urlRx.find(s) ?: continue
                val u = m.value
                if (u.startsWith("https://")) https++ else { http++; if (httpSample.size < 12 && httpSample.none { it == u }) httpSample.add(u) }
            }
            if (http > 0) issues.add(ApkIssue("MEDIUM", t("عناوين HTTP بلا تشفير داخل الكود ($http)", "cleartext http:// endpoints in the code ($http)"), httpSample.joinToString("\n") + "\n" + t("استخدمها في اعتراض حركة التطبيق على شبكتك/جهازك؛ أصلحها بـ HTTPS + networkSecurityConfig.", "Use them to intercept the app's traffic on your own device/network; fix with HTTPS + networkSecurityConfig.")))
            if (https > 0) sb.append(t("روابط https: ", "https links: ")).append(https).append("\n")
            val kw = linkedMapOf(
                "AES/ECB" to "MEDIUM|" + t("تشفير AES/ECB (نمط ضعيف)", "AES/ECB (weak mode)"),
                "setJavaScriptEnabled" to "LOW|" + t("WebView مع JavaScript مفعّل", "WebView with JavaScript enabled"),
                "addJavascriptInterface" to "MEDIUM|" + t("جسر JS في WebView (خطر حقن إن حمّل محتوى غير موثوق)", "WebView JavaScript bridge (injection risk with untrusted content)"),
                "TrustManager" to "MEDIUM|" + t("TrustManager مخصص (احتمال تجاوز تحقق TLS)", "custom TrustManager (possible TLS bypass)"),
                "setHostnameVerifier" to "MEDIUM|" + t("مُتحقِّق اسم مضيف مخصص (خطر تجاوز TLS)", "custom hostname verifier (TLS bypass risk)"),
                "DexClassLoader" to "MEDIUM|" + t("تحميل كود ديناميكي (DexClassLoader)", "dynamic code loading (DexClassLoader)"),
                "MODE_WORLD_READABLE" to "HIGH|" + t("MODE_WORLD_READABLE (ملفات يقرأها كل التطبيقات)", "MODE_WORLD_READABLE (files readable by all apps)"),
                "Runtime.exec" to "LOW|" + t("استخدام Runtime.exec (سطح تنفيذ أوامر)", "Runtime.exec usage (command execution surface)"),
                "isDebuggerConnected" to "LOW|" + t("فحص مضاد للتنقيح (isDebuggerConnected)", "anti-debug check (isDebuggerConnected)"),
                "getExternalStorageDirectory" to "LOW|" + t("كتابة/قراءة على التخزين الخارجي", "external storage usage")
            )
            for ((k, v) in kw) {
                if (strs.any { it.contains(k) }) {
                    val sev = v.substringBefore('|'); val title = v.substringAfter('|')
                    issues.add(ApkIssue(sev, title, t("موجودة في نصوص DEX: ", "found in DEX strings: ") + k))
                }
            }
            val secretRx = linkedMapOf(
                Regex("AIza[0-9A-Za-z_\\-]{35}") to ("HIGH|" + t("مفتاح Google API مكشوف في الكود", "exposed Google API key")),
                Regex("AKIA[0-9A-Z]{16}") to ("HIGH|" + t("مفتاح AWS Access Key مكشوف", "exposed AWS access key")),
                Regex("ghp_[A-Za-z0-9]{36}") to ("HIGH|" + t("توكن GitHub مكشوف", "exposed GitHub token")),
                Regex("sk_live_[0-9A-Za-z]{16,}") to ("HIGH|" + t("مفتاح Stripe حقيقي مكشوف", "exposed Stripe live key")),
                Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----") to ("HIGH|" + t("مفتاح خاص مضمّن", "embedded private key"))
            )
            for ((rx, v) in secretRx) {
                val hit = strs.firstOrNull { rx.containsMatchIn(it) }
                if (hit != null) issues.add(ApkIssue(v.substringBefore('|'), v.substringAfter('|'), t("أول 12 حرفاً: ", "first 12 chars: ") + hit.take(12) + "… (" + t("أبطل المفتاح وأعد إصداره", "revoke and rotate it") + ")"))
            }
            if (strs.any { it.contains("AndroidKeyStore") } || strs.any { it.contains("KeyStore") }) sb.append(t("يستخدم KeyStore لتخزين المفاتيح ✓", "uses KeyStore for keys ✓")).append("\n")
            if (strs.any { it.contains("BiometricPrompt") }) sb.append(t("يستخدم BiometricPrompt ✓", "uses BiometricPrompt ✓")).append("\n")
        }
    } catch (e: Throwable) {
        return "error: " + (e.message ?: "cannot read the APK")
    }
    if (appDebuggable) issues.add(ApkIssue("HIGH", "التطبيق قابل للتنقيح (android:debuggable=true)", "A debuggable build exposes the app to adb shell / run-as / debugger attach on your own device: inspect data, bypass checks, read logs."))
    if (appClear) issues.add(ApkIssue("MEDIUM", "usesCleartextTraffic=true", "HTTP traffic is allowed app-wide: arp/MITM on your own network can read or alter it."))
    if (appBackup) issues.add(ApkIssue("MEDIUM", "allowBackup=true", "adb backup may export app data (tokens, databases)."))
    if (appNetSec) sb.append(t("networkSecurityConfig مخصص موجود (راجع ملف XML: هل تقبل شهادات المستخدم؟)", "custom networkSecurityConfig present (check its XML: does it trust user CAs?)")).append("\n")
    if (targetSdk.isNotBlank() && targetSdk.toIntOrNull() != null && (targetSdk.toIntOrNull() ?: 0) < 28)
        sb.append(t("targetSdk منخفض (<28): كثير من قيود الأمان لا تُطبَّق", "low targetSdk (<28): several security mitigations do not apply")).append("\n")
    val dang = perms.filter { it in DANGEROUS }
    if (dang.isNotEmpty()) issues.add(ApkIssue("INFO", t("أذونات خطرة مطلوبة (${dang.size})", "dangerous permissions requested (${dang.size})"), dang.joinToString(", ") + "\n" + t("كل إذن زائد = سطح مخاطر؛ احذف ما لا تحتاجه.", "every surplus permission is risk surface; remove what you do not need.")))
    if (exportedList.isNotEmpty()) issues.add(ApkIssue("MEDIUM", t("مكوّنات مصدَّرة (${exportedList.size})", "exported components (${exportedList.size})"), exportedList.take(25).joinToString("\n") + "\n" + t("جرّبها على نسختك: adb shell am start -n $pkg/<name> أو content query --uri content://<authority>", "Try them on your own build: adb shell am start -n $pkg/<name> or content query --uri content://<authority>")))
    // report
    sb.insert(0, "📦 " + file.name + " (" + (file.length() / 1024 / 1024) + " MB) · " + pkg + " · v" + verName + " (" + verCode + ") · minSdk " + minSdk + " · targetSdk " + targetSdk + "\n")
    sb.append("📄 dex: ").append(dex.size).append(" · abis: ").append(abis.joinToString(", ").ifBlank { "-" }).append(" · permissions: ").append(perms.size)
        .append(" · components: ").append(compLines.size).append("\n")
    sb.append("🔐 ").append(sigInfo).append("\n")
    if (compLines.isNotEmpty()) { sb.append("🧩 ").append(t("المكوّنات", "components")).append(":\n"); compLines.take(40).forEach { sb.append("  • ").append(it).append("\n") } }
    if (perms.isNotEmpty()) { sb.append("🛡 ").append(t("الأذونات", "permissions")).append(": ").append(perms.joinToString(", ")).append("\n") }
    val order = listOf("HIGH", "MEDIUM", "LOW", "INFO")
    sb.append("\n⚠️ ").append(t("النتائج", "findings")).append(" (").append(issues.size).append("):\n")
    for (s in order) issues.filter { it.sev == s }.forEach { sb.append("[").append(it.sev).append("] ").append(it.title).append("\n   ").append(it.detail.replace("\n", "\n   ")).append("\n") }
    if (issues.isEmpty()) sb.append(t("لا نتائج بارزة بهذا الفحص الساكن — هذا لا ينفي وجود ثغرات منطقية تحتاج اختباراً ديناميكياً.", "no notable findings in this static pass — it does not rule out logic flaws that need dynamic testing.")).append("\n")
    sb.append("\n🔎 ").append(t("الخطوة التالية المقترحة", "suggested next steps")).append(": ").append(t("شغّل التطبيق على جهازك مع وسيط (Caido/Burp إن ركّبتهما) وأعد اختبار المكوّنات المصدَّرة والعناوين، أو استخدم expert_task لخطة اختبار متكاملة.", "run the app on your own device behind a proxy (Caido/Burp if installed) and retest exported components and endpoints, or use expert_task for a full test plan."))
    return sb.toString()
}

/** Tool entry: analyses a stored APK (~/scan/<name>.apk) or lists what is stored. */
suspend fun apkAnalyze(act: MainActivity, path: String): String = withContext(Dispatchers.IO) {
    val dir = apkDir(act)
    val stored = dir.listFiles()?.filter { it.name.endsWith(".apk", true) }?.joinToString(", ") { it.name + " (" + (it.length() / 1024) + " KB)" } ?: "(none)"
    val p = path.trim()
    if (p.isBlank()) return@withContext "stored APKs: " + stored + " — import one via Settings → APK analysis (file picker)."
    val f = when {
        p.startsWith("~/scan/") -> File(dir, p.removePrefix("~/scan/"))
        p.startsWith("/") -> File(p)
        else -> File(dir, p)
    }
    if (!f.exists()) return@withContext "error: APK not found. Stored: " + stored + ". Import it via Settings → APK analysis."
    analyzeApk(f)
}

/** Settings card: pick an APK and get the static review. */
@Composable fun ApkCard(act: MainActivity, setDiag: (String) -> Unit) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) Store.appScope.launch {
            setDiag(t("جارٍ استيراد الملف وتحليله…", "Importing and analyzing the file…"))
            val imp = apkImport(act, uri)
            if (imp.startsWith("✓")) {
                val nm = imp.substringAfter("~/scan/")
                setDiag(imp + "\n\n" + apkAnalyze(act, "~/scan/" + nm))
            } else setDiag(imp)
        }
    }
    G(t("تحليل التطبيقات (APK) وكشف مواطن الضعف", "APK analysis and weakness discovery"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("اختر ملف APK: يقرأ التطبيق الـ manifest الثنائي (الحزمة، الإصدارات، الأذونات، المكوّنات المصدَّرة، debuggable، allowBackup، usesCleartextTraffic، networkSecurityConfig)، ويتحقق من شهادة التوقيع وخوارزميتها، وينقّب في نصوص classes*.dex عن روابط http:// والمفاتيح المكشوفة (AIza…، AKIA…، ghp_…، sk_live_…، مفاتيح خاصة) وأساليب ضعف (AES/ECB، WebView JS bridge، TrustManager، DexClassLoader…). التقرير يرتّب النتائج بالخطورة مع خطوة تحقق عملية لكل منها. للنموذج: أداة apk_analyze {path: \"~/scan/<name>.apk\"}.",
        "Pick an APK: the app parses the binary manifest (package, versions, permissions, exported components, debuggable, allowBackup, usesCleartextTraffic, networkSecurityConfig), checks the signing certificate and its algorithm, and digs strings out of classes*.dex for http:// endpoints, exposed keys (AIza…, AKIA…, ghp_…, sk_live_…, private keys) and weak patterns (AES/ECB, WebView JS bridge, TrustManager, DexClassLoader…). The report ranks findings by severity with a practical verification step for each. For the model: apk_analyze {path: \"~/scan/<name>.apk\"}."), 12)
    Row { TextButton({ pick.launch("application/vnd.android.package-archive") }) { Text(t("اختيار APK وتحليله", "Pick an APK and analyze"), color = Gold) } }
    G(t("تحليل ساكن (لا يُنفَّذ كود التطبيق) وبلا إنترنت — استخدمه لتطبيقاتك أو ما لديك تصريح بمراجعتها.", "Static analysis (the app's code never runs), no internet — use it on your own apps or ones you are authorised to review."), 11)
}
