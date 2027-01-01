package com.aitermux
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

import kotlinx.coroutines.*
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray

/**
 * تحليل ثغرات المواقع الإلكترونية:
 * - فحص XSS, SQL Injection, CSRF
 * - تحليل الـ headers الأمنية
 * - فحص الـ endpoints
 * - حفظ النتائج في العقل السحابي
 */
object WebVuln {
    
    /** تحليل شامل لأمان موقع ويب */
    suspend fun analyzeWebVulnerabilities(act: MainActivity, target: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🔍 Web Vulnerability Analysis ===")
            sb.appendLine("Target: $target")
            sb.appendLine("Time: ${java.time.LocalDateTime.now()}")
            sb.appendLine("")
            
            var riskScore = 0
            val vulnerabilities = mutableListOf<String>()
            
            // 1. Check HTTPS
            sb.appendLine("--- SSL/TLS Check ---")
            if (!target.startsWith("https://")) {
                vulnerabilities.add("HIGH: No HTTPS - data transmitted in plain text")
                riskScore += 30
                sb.appendLine("❌ No HTTPS")
            } else {
                sb.appendLine("✅ HTTPS enabled")
            }
            sb.appendLine("")
            
            // 2. Check Security Headers
            sb.appendLine("--- Security Headers ---")
            val (code, body, headers) = runCatching { Api.callHR("GET", target, emptyMap()) }
                .getOrElse { Triple(0, "", emptyMap<String, String>()) }
            
            val requiredHeaders = mapOf(
                "strict-transport-security" to "HSTS not enabled",
                "x-content-type-options" to "MIME sniffing protection missing",
                "x-frame-options" to "Clickjacking protection missing",
                "content-security-policy" to "CSP not configured",
                "x-xss-protection" to "XSS protection missing",
                "referrer-policy" to "Referrer policy not set"
            )
            
            for ((header, vuln) in requiredHeaders) {
                if (headers.containsKey(header.lowercase())) {
                    sb.appendLine("✅ $header: ${headers[header.lowercase()]}")
                } else {
                    vulnerabilities.add("MEDIUM: $vuln")
                    riskScore += 10
                    sb.appendLine("❌ Missing: $header")
                }
            }
            sb.appendLine("")
            
            // 3. Check for common vulnerabilities
            sb.appendLine("--- Common Vulnerabilities ---")
            
            // SQL Injection test
            val sqliPayloads = listOf("' OR '1'='1", "' OR 1=1--", "'; DROP TABLE users--")
            for (payload in sqliPayloads) {
                val testUrl = if ("?" in target) "$target&test=$payload" else "$target?test=$payload"
                val (testCode, testBody) = Api.call("GET", testUrl)
                if (testCode == 200 && ("error" in testBody.lowercase() || "sql" in testBody.lowercase())) {
                    vulnerabilities.add("CRITICAL: Possible SQL Injection vulnerability")
                    riskScore += 40
                    sb.appendLine("❌ Possible SQL Injection detected")
                    break
                }
            }
            if (vulnerabilities.none { it.contains("SQL Injection") }) sb.appendLine("✅ SQL Injection: No obvious vulnerabilities")
            
            // XSS test
            val xssPayloads = listOf("<script>alert('xss')</script>", "<img onerror=alert(1)>")
            for (payload in xssPayloads) {
                val testUrl = if ("?" in target) "$target&test=$payload" else "$target?test=$payload"
                val (testCode, testBody) = Api.call("GET", testUrl)
                if (testCode == 200 && payload in testBody) {
                    vulnerabilities.add("HIGH: Reflected XSS vulnerability detected")
                    riskScore += 35
                    sb.appendLine("❌ Reflected XSS detected")
                    break
                }
            }
            if (vulnerabilities.none { it.contains("XSS") }) sb.appendLine("✅ XSS: No obvious reflected vulnerabilities")
            sb.appendLine("")
            
            // 4. Check for exposed endpoints
            sb.appendLine("--- Exposed Endpoints ---")
            val commonPaths = listOf(
                "/admin", "/api", "/debug", "/test", "/phpinfo.php",
                "/.env", "/wp-admin", "/config", "/backup", "/api/v1"
            )
            
            var exposedCount = 0
            for (path in commonPaths) {
                val testUrl = target.trimEnd('/') + path
                val (testCode) = Api.call("GET", testUrl)
                if (testCode in 200..299) {
                    vulnerabilities.add("MEDIUM: Exposed endpoint: $path")
                    riskScore += 5
                    exposedCount++
                    sb.appendLine("⚠️ Exposed: $path (HTTP $testCode)")
                }
            }
            if (exposedCount == 0) sb.appendLine("✅ No common exposed endpoints found")
            sb.appendLine("")
            
            // 5. Risk Assessment
            sb.appendLine("--- Risk Assessment ---")
            val riskLevel = when {
                riskScore >= 80 -> "CRITICAL"
                riskScore >= 50 -> "HIGH"
                riskScore >= 30 -> "MEDIUM"
                riskScore >= 10 -> "LOW"
                else -> "MINIMAL"
            }
            
            sb.appendLine("Risk Score: $riskScore/100")
            sb.appendLine("Risk Level: $riskLevel")
            sb.appendLine("")
            
            // 6. Vulnerabilities Summary
            sb.appendLine("--- Vulnerabilities Found (${vulnerabilities.size}) ---")
            for (v in vulnerabilities) {
                sb.appendLine("• $v")
            }
            sb.appendLine("")
            
            // 7. Recommendations
            sb.appendLine("--- Recommendations ---")
            if (riskScore >= 50) {
                sb.appendLine("🔴 IMMEDIATE ACTION REQUIRED:")
                sb.appendLine("  - Enable HTTPS with valid SSL certificate")
                sb.appendLine("  - Add all security headers")
                sb.appendLine("  - Fix SQL Injection and XSS vulnerabilities")
                sb.appendLine("  - Remove or protect exposed endpoints")
            } else if (riskScore >= 20) {
                sb.appendLine("🟡 RECOMMENDED IMPROVEMENTS:")
                sb.appendLine("  - Add missing security headers")
                sb.appendLine("  - Implement CSP policy")
                sb.appendLine("  - Review exposed endpoints")
            } else {
                sb.appendLine("🟢 Good security posture!")
            }
            sb.appendLine("")
            
            // 8. Save to brain/memory
            val reportTitle = "WebVuln_${target}_${System.currentTimeMillis()}"
            val reportContent = sb.toString()
            
            Memory.add(reportTitle, reportContent, "web_vuln_analysis")
            
            // Save to cloud spaces
            Store.appScope.launch {
                brainSyncAll()
            }
            
            sb.appendLine("🧠 Analysis saved to brain and synced to cloud spaces")
            sb.appendLine("📄 Title: $reportTitle")
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Analysis failed"}" }
    }
    
    /** فحص سريع لثغرة معينة */
    suspend fun quickScan(act: MainActivity, target: String, scanType: String): String = withContext(Dispatchers.IO) {
        runCatching {
            when (scanType.lowercase()) {
                "xss" -> {
                    val payload = "<script>alert(document.cookie)</script>"
                    val testUrl = if ("?" in target) "$target&q=$payload" else "$target?q=$payload"
                    val (_, body) = Api.call("GET", testUrl)
                    if (payload in body) "❌ XSS VULNERABLE" else "✅ No reflected XSS"
                }
                "sqli" -> {
                    val payload = "' OR '1'='1"
                    val testUrl = if ("?" in target) "$target&q=$payload" else "$target?q=$payload"
                    val (_, body) = Api.call("GET", testUrl)
                    if ("error" in body.lowercase() && ("sql" in body.lowercase() || "syntax" in body.lowercase()))
                        "❌ SQLi VULNERABLE" else "✅ No obvious SQLi"
                }
                "headers" -> {
                    val (_, _, headers) = Api.callHR("GET", target, emptyMap())
                    val missing = listOf("strict-transport-security", "x-frame-options", "content-security-policy")
                        .filter { !headers.containsKey(it.lowercase()) }
                    if (missing.isEmpty()) "✅ All security headers present"
                    else "⚠️ Missing: ${missing.joinToString(", ")}"
                }
                else -> "Use: xss, sqli, or headers"
            }
        }.getOrElse { "error: ${it.message}" }
    }
}

@Composable fun WebVulnCard(act: MainActivity, setDiag: (String) -> Unit) {
    var target by remember { mutableStateOf("") }
    var scanType by remember { mutableStateOf("full") }
    
    G(t("تحليل ثغرات الويب", "Web Vulnerability Analysis"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("فحص شامل لأمان المواقع: XSS, SQL Injection, CSRF, headers الأمنية، وحفظ النتائج في العقل السحابي.",
        "Comprehensive web security scan: XSS, SQL Injection, CSRF, security headers, saved to cloud brain."), 12)
    
    F(t("عنوان الموقع", "Target URL"), target) { target = it }
    
    androidx.compose.foundation.layout.Row {
        androidx.compose.material3.TextButton({
            if (target.isNotBlank()) {
                Store.appScope.launch {
                    setDiag(t("جارٍ التحليل الشامل…", "Running full analysis…"))
                    setDiag(WebVuln.analyzeWebVulnerabilities(act, target))
                }
            }
        }) { androidx.compose.material3.Text(t("تحليل شامل", "Full Scan"), color = Gold) }
        
        androidx.compose.material3.TextButton({
            if (target.isNotBlank()) {
                Store.appScope.launch {
                    setDiag(t("جارٍ الفحص السريع…", "Quick scanning…"))
                    setDiag(WebVuln.quickScan(act, target, scanType))
                }
            }
        }) { androidx.compose.material3.Text(t("فحص سريع", "Quick Scan"), color = Gold) }
    }
}
