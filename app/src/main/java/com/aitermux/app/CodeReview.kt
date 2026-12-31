package com.aitermux

import kotlinx.coroutines.*
import kotlinx.coroutines.withContext

/** مراجعة الكود تلقائياً */
suspend fun codeReviewTool(act: MainActivity, path: String): String = withContext(Dispatchers.IO) {
    runCatching {
        if (path.isBlank()) return@runCatching "error: path is empty"
        
        val cmd = if (path.endsWith("/")) {
            "find $path -name '*.kt' -o -name '*.java' -o -name '*.py' -o -name '*.js' -o -name '*.ts' | head -20 | xargs cat 2>/dev/null | head -3000"
        } else {
            "cat $path 2>/dev/null | head -3000"
        }
        
        val code = Termux.execWait(act, cmd, 30000)?.second ?: ""
        if (code.isBlank()) return@runCatching "error: no code found at $path"
        
        val prompt = """
            Review this code for:
            1. Bugs and logic errors
            2. Security vulnerabilities
            3. Performance issues
            4. Code smells and bad practices
            5. Suggestions for improvement
            
            Code:
            $code
            
            Output a structured review report.
        """.trimIndent()
        
        val result = autoCall(act, listOf(Msg("user", prompt)), emptyList(), "code")
        result.fold({ it.take(4000) }, { "review error: ${it.message}" })
    }.getOrElse { "error: ${it.message ?: "Review failed"}" }
}

/** البحث عن ثغرات معروفة */
suspend fun exploitSearchTool(act: MainActivity, target: String): String = withContext(Dispatchers.IO) {
    runCatching {
        if (target.isBlank()) return@runCatching "error: target is empty"
        
        val sb = StringBuilder()
        sb.appendLine("=== 🔍 Exploit Search for: $target ===")
        
        sb.appendLine("\nSearching GitHub...")
        val ghSearch = webSearch("exploit $target vulnerability", "github")
        sb.appendLine(ghSearch)
        
        sb.appendLine("\nSearching web...")
        val webSearch = webFetch("https://www.exploit-db.com/search?q=$target")
        sb.appendLine(webSearch.take(2000))
        
        sb.appendLine("\n⚠️ Only use this information for authorized testing!")
        sb.toString()
    }.getOrElse { "error: ${it.message ?: "Search failed"}" }
}

/** اختبار اختراق كامل */
suspend fun pentestFullTool(act: MainActivity, target: String): String = withContext(Dispatchers.IO) {
    runCatching {
        if (target.isBlank()) return@runCatching "error: target is empty"
        
        val sb = StringBuilder()
        sb.appendLine("=== 🎯 Full Penetration Test: $target ===")
        sb.appendLine("⚠️ Ensure you have authorization to test this target!")
        
        sb.appendLine("\n--- Step 1: Reconnaissance ---")
        val recon = secRun(act, "httpx", target, "")
        sb.appendLine(recon)
        
        sb.appendLine("\n--- Step 2: Vulnerability Scan ---")
        val scan = secRun(act, "nuclei", target, "-t cves")
        sb.appendLine(scan)
        
        sb.appendLine("\n--- Step 3: Port Scan ---")
        val ports = secRun(act, "nmap", target, "-sV -sC --top-ports 100")
        sb.appendLine(ports)
        
        sb.appendLine("\n--- Step 4: Report ---")
        val reportTitle = "pentest_${target}_${System.currentTimeMillis()}"
        val reportBody = sb.toString()
        reportSave(act, reportTitle, reportBody)
        
        sb.appendLine("✅ Full pentest complete. Report saved.")
        sb.toString()
    }.getOrElse { "error: ${it.message ?: "Pentest failed"}" }
}
