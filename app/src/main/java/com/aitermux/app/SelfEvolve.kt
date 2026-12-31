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
 * نظام التطور الذاتي للمساعد:
 * - إنشاء حسابات بريد مهمل تلقائياً
 * - التسجيل في خدمات AI جديدة
 * - إنشاء مساحات سحابية متعددة
 * - جلب أدوات ومهارات من الويب
 * - التبديل الذكي بين المزودين
 * - تعديل أكواده الذاتية
 */
object SelfEvolve {
    
    /** استراتيجية التبديل التلقائي بين المزودين */
    suspend fun smartProviderSwitch(act: MainActivity): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🔄 Smart Provider Switch ===")
            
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
            
            if (exhausted.isEmpty()) {
                sb.appendLine("✅ All providers are healthy")
                return@runCatching sb.toString()
            }
            
            for (ex in exhausted) {
                sb.appendLine("\n🔍 Finding replacement for ${ex.name}...")
                
                val replacements = findFreeAlternatives(ex)
                if (replacements.isNotEmpty()) {
                    for (r in replacements.take(2)) {
                        sb.appendLine("  → Adding: $r")
                        val newProv = Prov(
                            uid(),
                            r.name,
                            r.url,
                            r.key,
                            r.kind,
                            emptyList()
                        )
                        Store.provs.add(newProv)
                    }
                }
            }
            
            Store.save()
            sb.appendLine("\n✅ Provider switch complete")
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
    
    /** إنشاء مساحة سحابية جديدة باستخدام بريد مهمل */
    suspend fun createCloudBrainWithTempMail(act: MainActivity): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== ☁️ Creating Cloud Brain with Temp Mail ===")
            
            val mailAddr = TempMail.address.value.ifBlank { Store.tokens["mail_address"] ?: "" }
            
            if (mailAddr.isBlank()) {
                return@runCatching "⚠️ Please open 'Temp inbox' screen first to create an address"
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
                    val spaceResult = spaceCreate("evolved_brain_${uid()}")
                    sb.appendLine(spaceResult)
                }
            }
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Cloud creation failed"}" }
    }
    
    /** جلب أدوات ومهارات من الويب */
    suspend fun fetchToolsFromWeb(act: MainActivity, query: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🌐 Fetching Tools from Web ===")
            sb.appendLine("Query: $query")
            
            sb.appendLine("\nSearching GitHub...")
            val ghResults = webSearch(query, "github")
            sb.appendLine(ghResults)
            
            if ("ai" in query.lowercase() || "tool" in query.lowercase()) {
                sb.appendLine("\nSearching for AI tools...")
                val aiTools = listOf(
                    "https://github.com/langchain-ai/langchain",
                    "https://github.com/run-llama/llama_index",
                    "https://github.com/vllm-project/vllm"
                )
                
                for (repo in aiTools) {
                    sb.appendLine("Checking: $repo")
                    val info = webFetch(repo)
                    if (info.length > 100) {
                        sb.appendLine("  → Found useful tool")
                        Memory.add("Tool: $repo", info.take(1000), "web_fetch")
                    }
                }
            }
            
            Memory.add("Web tools search: $query", sb.toString().take(3000), "self_evolve")
            
            sb.appendLine("\n✅ Tools fetched and saved to memory")
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Fetch failed"}" }
    }
    
    /** تعديل الكود الذاتي للمساعد */
    suspend fun selfCodeEdit(act: MainActivity, file: String, changes: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🔧 Self Code Edit ===")
            sb.appendLine("File: $file")
            
            val readCmd = "cat $file 2>/dev/null | head -500"
            val current = Termux.execWait(act, readCmd, 30000)?.second ?: ""
            
            if (current.isBlank()) {
                return@runCatching "error: File not found: $file"
            }
            
            sb.appendLine("Current content (first 500 chars):")
            sb.appendLine(current.take(500))
            
            val prompt = """
                You are editing a Kotlin file for an AI assistant app.
                Current content:
                $current
                
                Requested changes:
                $changes
                
                Output ONLY the complete modified file content, nothing else.
            """.trimIndent()
            
            val result = autoCall(act, listOf(Msg("user", prompt)), emptyList(), "code")
            
            result.onSuccess { newCode ->
                val tempFile = "/tmp/edit_${System.currentTimeMillis()}.kt"
                val b64 = android.util.Base64.encodeToString(newCode.toByteArray(), android.util.Base64.NO_WRAP)
                
                Termux.execWait(act, "echo $b64 | base64 -d > $tempFile", 10000)
                
                val diffCmd = "diff -u $file $tempFile 2>/dev/null | head -100"
                val diff = Termux.execWait(act, diffCmd, 10000)?.second ?: ""
                
                sb.appendLine("\n--- Changes (diff) ---")
                sb.appendLine(diff)
                
                val backup = "$file.backup_${System.currentTimeMillis()}"
                Termux.execWait(act, "cp $file $backup", 5000)
                
                Termux.execWait(act, "mv $tempFile $file", 5000)
                
                sb.appendLine("\n✅ Code updated! Backup: $backup")
            }
            
            result.onFailure {
                sb.appendLine("\n❌ Code generation failed: ${it.message}")
            }
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Self edit failed"}" }
    }
    
    /** إنشاء حسابات متعددة للخدمات */
    suspend fun createMultipleAccounts(act: MainActivity, service: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 📧 Creating Multiple Accounts ===")
            sb.appendLine("Service: $service")
            
            val accounts = mutableListOf<String>()
            
            for (i in 1..3) {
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
            sb.appendLine("Saved to: evolve_${service}_account_*")
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Account creation failed"}" }
    }
    
    /** ترقية المهارات تلقائياً */
    suspend fun autoUpgradeSkills(act: MainActivity): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🚀 Auto Upgrading Skills ===")
            
            val skills = listOf(
                "kotlin android ai assistant",
                "reverse engineering apk analysis",
                "security testing automation",
                "cloud deployment kotlin"
            )
            
            for (skill in skills) {
                sb.appendLine("Learning: $skill")
                val result = learnSkillsFromGithub(skill, 2)
                sb.appendLine("  → $result")
            }
            
            sb.appendLine("\n✅ Skills upgraded")
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Upgrade failed"}" }
    }
}

@Composable fun SelfEvolveCard(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("التطور الذاتي للمساعد", "Self-Evolution System"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("تبديل تلقائي بين مزودي AI، إنشاء مساحات سحابية، جلب أدوات من الويب، وتعديل الكود الذاتي.",
        "Auto-switch between AI providers, create cloud spaces, fetch tools from web, and self-edit code."), 12)
    
    Row {
        TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ التبديل بين المزودين…", "Switching providers…"))
                setDiag(SelfEvolve.smartProviderSwitch(act))
            }
        }) { Text(t("تبديل المزودين", "Switch Providers"), color = Gold) }
        
        TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ إنشاء الدماغ السحابي…", "Creating cloud brain…"))
                setDiag(SelfEvolve.createCloudBrainWithTempMail(act))
            }
        }) { Text(t("إنشاء دماغ سحابي", "Create Cloud Brain"), color = Gold) }
    }
    
    Row {
        TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ ترقية المهارات…", "Upgrading skills…"))
                setDiag(SelfEvolve.autoUpgradeSkills(act))
            }
        }) { Text(t("ترقية المهارات", "Upgrade Skills"), color = Gold) }
    }
}
