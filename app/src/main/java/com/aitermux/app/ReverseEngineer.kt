package com.aitermux

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * أدوات الهندسة العكسية المتقدمة:
 * - تحليل APKs (manifest, permissions, strings, resources)
 * - Decompile DEX files
 * - تحليل الـ dependencies
 * - استخراج الـ API endpoints
 * - تحليل الـ certificates
 */
object ReverseEngineer {
    
    /** تحليل شامل لملف APK */
    suspend fun analyzeApkDeep(act: MainActivity, apkPath: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val apk = File(apkPath)
            if (!apk.exists()) return@runCatching "error: APK file not found: $apkPath"
            
            val sb = StringBuilder()
            sb.appendLine("=== 📱 APK Deep Analysis Report ===")
            sb.appendLine("File: ${apk.name}")
            sb.appendLine("Size: ${apk.length()} bytes")
            sb.appendLine("")
            
            // 1. Manifest Analysis
            sb.appendLine("--- Manifest Analysis ---")
            val manifest = extractManifest(act, apkPath)
            sb.appendLine(manifest)
            sb.appendLine("")
            
            // 2. Permissions
            sb.appendLine("--- Permissions ---")
            val perms = extractPermissions(act, apkPath)
            sb.appendLine(perms)
            sb.appendLine("")
            
            // 3. API Endpoints
            sb.appendLine("--- API Endpoints Found ---")
            val endpoints = extractEndpoints(act, apkPath)
            sb.appendLine(endpoints)
            sb.appendLine("")
            
            // 4. Certificates
            sb.appendLine("--- Signing Certificates ---")
            val certs = extractCerts(act, apkPath)
            sb.appendLine(certs)
            sb.appendLine("")
            
            // 5. Interesting Strings
            sb.appendLine("--- Interesting Strings ---")
            val strings = extractStrings(act, apkPath)
            sb.appendLine(strings)
            
            // Save report
            val reportPath = "~/reports/apk_analysis_${apk.name}_${System.currentTimeMillis()}.md"
            Termux.execWait(act, "mkdir -p ~/reports && echo '${sb.toString().replace("'", "'\\''")}' > $reportPath")
            
            sb.appendLine("")
            sb.appendLine("📄 Report saved to: $reportPath")
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Analysis failed"}" }
    }
    
    private suspend fun extractManifest(act: MainActivity, apkPath: String): String {
        val cmd = "aapt dump xmltree $apkPath AndroidManifest.xml 2>/dev/null | head -200 || echo 'aapt not available'"
        val x = Termux.execWait(act, cmd, 60000)
        return x?.second?.take(3000) ?: "Could not extract manifest"
    }
    
    private suspend fun extractPermissions(act: MainActivity, apkPath: String): String {
        val cmd = "aapt dump permissions $apkPath 2>/dev/null || echo 'aapt not available'"
        val x = Termux.execWait(act, cmd, 30000)
        return x?.second?.take(2000) ?: "Could not extract permissions"
    }
    
    private suspend fun extractEndpoints(act: MainActivity, apkPath: String): String {
        val cmd = """
            unzip -p $apkPath classes.dex 2>/dev/null | strings | grep -E 'https?://[a-zA-Z0-9._/:@?&=%-]+' | sort -u | head -50 ||
            unzip -l $apkPath 2>/dev/null | grep -E '\.(json|xml|properties)' | head -20
        """.trimIndent()
        val x = Termux.execWait(act, cmd, 60000)
        return x?.second?.take(3000) ?: "Could not extract endpoints"
    }
    
    private suspend fun extractCerts(act: MainActivity, apkPath: String): String {
        val cmd = "keytool -printcert -jarfile $apkPath 2>/dev/null || apksigner verify --print-certs $apkPath 2>/dev/null || echo 'no cert tool'"
        val x = Termux.execWait(act, cmd, 30000)
        return x?.second?.take(1500) ?: "Could not extract certificates"
    }
    
    private suspend fun extractStrings(act: MainActivity, apkPath: String): String {
        val patterns = listOf(
            "api[_-]?key", "token", "secret", "password", "credential",
            "http://", "https://", "endpoint", "server", "host",
            "database", "mysql", "postgres", "mongodb", "redis",
            "aws_", "azure_", "gcp_", "firebase"
        )
        val pattern = patterns.joinToString("|")
        val cmd = "unzip -p $apkPath classes.dex 2>/dev/null | strings | grep -iE '$pattern' | head -30"
        val x = Termux.execWait(act, cmd, 60000)
        return x?.second?.take(2000) ?: "Could not extract strings"
    }
    
    /** Decompile DEX to readable format */
    suspend fun decompileDex(act: MainActivity, apkPath: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val tempDir = "/tmp/dex_${System.currentTimeMillis()}"
            Termux.execWait(act, "mkdir -p $tempDir", 5000)
            
            Termux.execWait(act, "unzip -j $apkPath 'classes*.dex' -d $tempDir 2>/dev/null", 30000)
            
            val cmd = """
                cd $tempDir &&
                ls classes*.dex 2>/dev/null | while read dex; do
                    echo "=== ${'$'}dex ===" &&
                    strings "${'$'}dex" | grep -E 'class |interface |public |private |protected ' | head -20
                done
            """.trimIndent()
            val x = Termux.execWait(act, cmd, 120000)
            
            Termux.execWait(act, "rm -rf $tempDir", 5000)
            
            x?.second?.take(5000) ?: "Decompilation not available"
        }.getOrElse { "error: ${it.message ?: "Decompilation failed"}" }
    }
    
    /** Compare two APKs for differences */
    suspend fun compareApks(act: MainActivity, apk1: String, apk2: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== APK Comparison ===")
            
            val f1 = File(apk1); val f2 = File(apk2)
            sb.appendLine("APK1: ${f1.name} (${f1.length()} bytes)")
            sb.appendLine("APK2: ${f2.name} (${f2.length()} bytes)")
            sb.appendLine("")
            
            sb.appendLine("--- Permission Differences ---")
            val cmd = """
                perms1=$(aapt dump permissions $apk1 2>/dev/null | sort)
                perms2=$(aapt dump permissions $apk2 2>/dev/null | sort)
                echo "Only in APK1:" && diff <(echo "${'$'}perms1") <(echo "${'$'}perms2") | grep "^<" | head -20
                echo "Only in APK2:" && diff <(echo "${'$'}perms1") <(echo "${'$'}perms2") | grep "^>" | head -20
            """.trimIndent()
            val x = Termux.execWait(act, cmd, 60000)
            sb.appendLine(x?.second?.take(2000) ?: "Could not compare")
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Comparison failed"}" }
    }
}

@Composable fun ReverseEngineerCard(act: MainActivity, setDiag: (String) -> Unit) {
    var apkPath by remember { mutableStateOf("") }
    
    G(t("أدوات الهندسة العكسية", "Reverse Engineering Tools"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("تحليل APKs، استخراج الـ manifests والـ permissions، إيجاد الـ API endpoints، تحليل الـ certificates، ومقارنة ملفات APK.",
        "Analyze APKs, extract manifests and permissions, find API endpoints, analyze certificates, and compare APK files."), 12)
    
    F(t("مسار ملف APK", "APK file path"), apkPath) { apkPath = it }
    
    Row {
        TextButton({
            if (apkPath.isNotBlank()) {
                Store.appScope.launch {
                    setDiag(t("جارٍ التحليل…", "Analyzing…"))
                    setDiag(ReverseEngineer.analyzeApkDeep(act, apkPath))
                }
            }
        }) { Text(t("تحليل APK", "Analyze APK"), color = Gold) }
        
        TextButton({
            if (apkPath.isNotBlank()) {
                Store.appScope.launch {
                    setDiag(t("جارٍ فك التشفير…", "Decompiling…"))
                    setDiag(ReverseEngineer.decompileDex(act, apkPath))
                }
            }
        }) { Text(t("فك DEX", "Decompile DEX"), color = Gold) }
    }
}
