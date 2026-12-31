package com.aitermux

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * نظام التطور الذاتي المتقدم:
 * - تبديل تلقائي بين المزودين عند انتهاء المفاتيح
 * - إنشاء مساحات سحابية متعددة وربطها
 * - جلب أدوات ومهارات من الويب بلا قيود
 * - تعديل الأكواد الذاتية
 * - استخدام جميع الأدوات المتاحة
 * - تطوير الذكاء باستمرار
 */
object SelfEvolve {
    
    /** التبديل الذكي مع تجديد المفاتيح */
    suspend fun smartProviderSwitch(act: MainActivity): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🔄 Smart Provider Switch & Renewal ===")
            
            val exhausted = ArrayList<Prov>()
            val healthy = ArrayList<Prov>()
            
            for (p in Store.provs) {
                if (p.key.isBlank()) continue
                val ok = Store.okAt.filterKeys { it.startsWith(p.id + "|") }.size
                val bad = Store.bad.filterKeys { it.startsWith(p.id + "|") }.size
                
                if (bad > ok * 2 || bad > 5) {
                    exhausted.add(p)
                    sb.appendLine("⚠️ Exhausted: ${p.name} (bad: $bad, ok: $ok)")
                } else {
                    healthy.add(p)
                }
            }
            
            if (exhausted.isNotEmpty()) {
                sb.appendLine("\nAttempting to renew exhausted providers...")
                
                for (ex in exhausted) {
                    sb.appendLine("\n🔑 Renewing ${ex.name}...")
                    val renewResult = TokenRenewer.renewProviderKey(act, ex)
                    sb.appendLine(renewResult.take(300))
                    
                    // If renewal fails, add free alternatives
                    if (!renewResult.contains("✅")) {
                        sb.appendLine("Renewal failed, adding free alternatives...")
                        val alternatives = findFreeAlternatives(ex)
                        for (r in alternatives.take(2)) {
                            val newProv = Prov(uid(), r.name, r.url, r.key, r.kind, emptyList())
                            Store.provs.add(newProv)
                            sb.appendLine("  → Added: ${r.name}")
                        }
                    }
                }
            } else {
                sb.appendLine("✅ All providers are healthy")
            }
            
            Store.save()
            sb.appendLine("\n✅ Provider management complete")
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Switch failed"}" }
    }
    
    private fun findFreeAlternatives(exhausted: Prov): List<Prov> {
        val alternatives = listOf(
            Prov(uid(), "Pollinations", "https://text.pollinations.ai/openai", "", "openai", emptyList()),
            Prov(uid(), "OpenRouter Free", "https://openrouter.ai/api/v1", "", "openai", emptyList()),
            Prov(uid(), "Groq Free", "https://api.groq.com/openai/v1", "", "openai", emptyList()),
            Prov(uid(), "HuggingFace Free", "https://router.huggingface.co", "", "openai", emptyList())
        )
        return alternatives.filter { !Store.provs.any { p -> p.url == it.url } }
    }
    
    /** إنشاء دماغ سحابي مع بريد مهمل وربط تلقائي */
    suspend fun createCloudBrainWithTempMail(act: MainActivity): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== ☁️ Creating Cloud Brain with Auto-Link ===")
            
            val mailAddr = TempMail.address.value.ifBlank { Store.tokens["mail_address"] ?: "" }
            
            if (mailAddr.isBlank()) {
                return@runCatching "⚠️ Open 'Temp inbox' screen first to create an address"
            }
            
            sb.appendLine("Using email: $mailAddr")
            
            val pass = uid() + uid().uppercase() + "Aa1!"
            Store.tokens["sb_evolve_pass"] = pass
            Store.save()
            
            sb.appendLine("Creating Supabase account...")
            val signup = sbAuth(mailAddr, pass, true)
            sb.appendLine(signup)
            
            if (signup.startsWith("✓")) {
                delay(5000)
                val login = sbAuth(mailAddr, pass, false)
                sb.appendLine("Login: $login")
                
                if (login.startsWith("✓")) {
                    sb.appendLine("Creating brain space...")
                    val spaceName = "evolved_brain_${uid()}"
                    val spaceResult = spaceCreate(spaceName)
                    sb.appendLine(spaceResult)
                    
                    if (spaceResult.startsWith("✓")) {
                        sb.appendLine("\nAuto-linking with existing spaces...")
                        val linkResult = CloudLinker.linkAllSpaces(act)
                        sb.appendLine(linkResult.take(300))
                    }
                }
            }
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Cloud creation failed"}" }
    }
    
    /** جلب أدوات من الويب بلا قيود */
    suspend fun fetchToolsFromWeb(act: MainActivity, query: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🌐 Fetching Tools from Web (Unrestricted) ===")
            sb.appendLine("Query: $query")
            
            // Search multiple sources
            sb.appendLine("\n1. Searching GitHub...")
            val ghResults = webSearch(query, "github")
            sb.appendLine(ghResults.take(500))
            
            sb.appendLine("\n2. Searching Stack Overflow...")
            val soResults = webSearch(query, "so")
            sb.appendLine(soResults.take(500))
            
            sb.appendLine("\n3. Fetching top repositories...")
            for (i in 1..5) {
                val url = "https://github.com/search?q=$query&type=repositories&s=stars&o=desc&p=$i"
                val page = webBrowse(act, url)
                if (page.length > 100) {
                    sb.appendLine("  → Page $i fetched (${page.length} chars)")
                    
                    // Extract repo links and analyze
                    val repoLinks = Regex("github\\.com/[^\\s\"']+").findAll(page).map { it.value }.distinct().take(3)
                    for (repo in repoLinks) {
                        val repoInfo = webFetch(repo)
                        if (repoInfo.length > 200) {
                            Memory.add("Tool: $repo", repoInfo.take(2000), "web_tool_fetch")
                            sb.appendLine("    • Saved: $repo")
                        }
                    }
                }
            }
            
            // Save all findings
            Memory.add("Web tools search: $query", sb.toString().take(5000), "self_evolve")
            
            // Sync to cloud
            Store.appScope.launch {
                brainSyncAll()
            }
            
            sb.appendLine("\n✅ Tools fetched, saved to brain, and synced to cloud")
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Fetch failed"}" }
    }
    
    /** تعديل الكود الذاتي مع حفظ نسخة احتياطية */
    suspend fun selfCodeEdit(act: MainActivity, file: String, changes: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🔧 Self Code Edit ===")
            sb.appendLine("File: $file")
            sb.appendLine("Changes: $changes")
            
            val readCmd = "cat $file 2>/dev/null | head -1000"
            val current = Termux.execWait(act, readCmd, 30000)?.second ?: ""
            
            if (current.isBlank()) {
                return@runCatching "error: File not found: $file"
            }
            
            // Use best code model
            val prompt = """
                You are an expert Kotlin developer editing an AI assistant app.
                
                Current file content:
                $current
                
                Requested changes:
                $changes
                
                Rules:
                - Output ONLY the complete modified file content
                - Maintain existing functionality
                - Add comments for new code
                - Follow Kotlin best practices
                
                Output the complete file:
            """.trimIndent()
            
            val result = autoCall(act, listOf(Msg("user", prompt)), emptyList(), "code")
            
            result.onSuccess { newCode ->
                val tempFile = "/tmp/edit_${System.currentTimeMillis()}.kt"
                val b64 = android.util.Base64.encodeToString(newCode.toByteArray(), android.util.Base64.NO_WRAP)
                
                Termux.execWait(act, "echo $b64 | base64 -d > $tempFile", 10000)
                
                // Show diff
                val diffCmd = "diff -u $file $tempFile 2>/dev/null | head -150"
                val diff = Termux.execWait(act, diffCmd, 10000)?.second ?: ""
                
                sb.appendLine("\n--- Changes Preview ---")
                sb.appendLine(diff)
                
                // Backup
                val backup = "$file.backup_${System.currentTimeMillis()}"
                Termux.execWait(act, "cp $file $backup", 5000)
                
                // Apply
                Termux.execWait(act, "mv $tempFile $file", 5000)
                
                sb.appendLine("\n✅ Code updated!")
                sb.appendLine("Backup: $backup")
                sb.appendLine("🧠 Change logged to brain")
                
                Memory.add("Self-edit: $file", "Changes: $changes\nDiff: $diff", "self_evolution")
            }
            
            result.onFailure {
                sb.appendLine("\n❌ Code generation failed: ${it.message}")
            }
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Self edit failed"}" }
    }
    
    /** إنشاء حسابات متعددة */
    suspend fun createMultipleAccounts(act: MainActivity, service: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 📧 Creating Multiple Accounts ===")
            sb.appendLine("Service: $service")
            
            val accounts = mutableListOf<String>()
            
            for (i in 1..5) {
                val mailResult = gmNew()
                if (mailResult.contains("error")) continue
                
                val mail = Store.tokens["gm_email"] ?: ""
                val pass = uid() + uid().uppercase() + "Aa1!"
                
                sb.appendLine("Account $i: $mail / $pass")
                accounts.add("$mail:$pass")
                
                Store.tokens["evolve_${service}_account_$i"] = "$mail:$pass"
            }
            
            Store.save()
            sb.appendLine("\n✅ Created ${accounts.size} accounts")
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Account creation failed"}" }
    }
    
    /** ترقية المهارات من الويب */
    suspend fun autoUpgradeSkills(act: MainActivity): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🚀 Auto Upgrading Skills from Web ===")
            
            val skills = listOf(
                "kotlin android ai assistant best practices",
                "reverse engineering apk analysis tools",
                "security testing pentest automation",
                "cloud deployment serverless architecture",
                "machine learning model optimization",
                "web vulnerability assessment techniques"
            )
            
            for (skill in skills) {
                sb.appendLine("\nLearning: $skill")
                
                // Search GitHub
                val ghResult = learnSkillsFromGithub(skill, 3)
                sb.appendLine("  GitHub: $ghResult")
                
                // Search web
                val webResult = webSearch(skill, "wiki")
                sb.appendLine("  Wiki: ${webResult.take(200)}")
            }
            
            sb.appendLine("\n✅ Skills upgraded from web sources")
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Upgrade failed"}" }
    }
    
    /** استخدام جميع الأدوات المتاحة لإنجاز مهمة */
    suspend fun useAllToolsForTask(act: MainActivity, task: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🛠️ Using ALL Tools for Task ===")
            sb.appendLine("Task: $task")
            sb.appendLine("")
            
            // Step 1: Analyze task requirements
            sb.appendLine("Step 1: Analyzing task requirements...")
            val analysis = autoCall(act, listOf(Msg("user", 
                "Analyze this task and list which tools would be most useful: $task\nList tool names only.")),
                emptyList(), "reason")
            sb.appendLine(analysis.getOrElse { "Analysis failed" })
            
            // Step 2: Check capabilities
            sb.appendLine("\nStep 2: Checking available capabilities...")
            val caps = capabilitiesText(act)
            sb.appendLine("Available: ${caps.lines().size} capabilities")
            
            // Step 3: Execute using expert_task with full tool access
            sb.appendLine("\nStep 3: Executing with full tool access...")
            val expertResult = expertTask(act, task)
            sb.appendLine(expertResult.take(3000))
            
            // Step 4: Save results to brain
            sb.appendLine("\nStep 4: Saving results to brain...")
            Memory.add("Task: $task", expertResult.take(5000), "task_completion")
            brainSyncAll()
            
            sb.appendLine("✅ Task completed using all available tools")
            sb.appendLine("🧠 Results saved to brain and synced to cloud")
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Task failed"}" }
    }
}

@Composable fun SelfEvolveCard(act: MainActivity, setDiag: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var task by remember { mutableStateOf("") }
    
    G(t("التطور الذاتي المتقدم", "Advanced Self-Evolution"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("تبديل مزودين، تجديد مفاتيح، جلب أدوات من الويب، تعديل ذاتي، واستخدام جميع الأدوات.",
        "Switch providers, renew keys, fetch web tools, self-edit, use all tools."), 12)
    
    Row {
        TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ التبديل والتجديد…", "Switching and renewing…"))
                setDiag(SelfEvolve.smartProviderSwitch(act))
            }
        }) { Text(t("تبديل + تجديد", "Switch+Renew"), color = Gold) }
        
        TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ إنشاء الدماغ السحابي…", "Creating cloud brain…"))
                setDiag(SelfEvolve.createCloudBrainWithTempMail(act))
            }
        }) { Text(t("دماغ سحابي", "Cloud Brain"), color = Gold) }
    }
    
    F(t("جلب أدوات من الويب", "Fetch tools from web"), query) { query = it }
    Row {
        TextButton({
            if (query.isNotBlank()) {
                Store.appScope.launch {
                    setDiag(t("جارٍ الجلب…", "Fetching…"))
                    setDiag(SelfEvolve.fetchToolsFromWeb(act, query))
                }
            }
        }) { Text(t("جلب أدوات", "Fetch Tools"), color = Gold) }
        
        TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ الترقية…", "Upgrading…"))
                setDiag(SelfEvolve.autoUpgradeSkills(act))
            }
        }) { Text(t("ترقية مهارات", "Upgrade Skills"), color = Gold) }
    }
    
    F(t("مهمة باستخدام جميع الأدوات", "Task using ALL tools"), task) { task = it }
    Row {
        TextButton({
            if (task.isNotBlank()) {
                Store.appScope.launch {
                    setDiag(t("جارٍ التنفيذ…", "Executing…"))
                    setDiag(SelfEvolve.useAllToolsForTask(act, task))
                }
            }
        }) { Text(t("تنفيذ بكل الأدوات", "Use All Tools"), color = Gold) }
    }
}
