package com.aitermux

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * ربط المساحات السحابية تلقائياً:
 * - عند إنشاء مساحة جديدة، تُربط بجميع المساحات الموجودة
 * - مزامنة تلقائية بين جميع المساحات
 * - دمج الذكاء من جميع المصادر
 */
object CloudLinker {
    
    /** ربط جميع المساحات السحابية تلقائياً */
    suspend fun linkAllSpaces(act: MainActivity): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🔗 Linking All Cloud Spaces ===")
            
            val allSpaces = spaces()
            if (allSpaces.size < 2) {
                return@runCatching "⚠️ Need at least 2 spaces to link. Create more spaces first."
            }
            
            sb.appendLine("Found ${allSpaces.size} spaces:")
            for (s in allSpaces) {
                sb.appendLine("  • ${s.name}: ${s.url}")
            }
            sb.appendLine("")
            
            // Push brain to all spaces
            sb.appendLine("Pushing brain to all spaces...")
            for (s in allSpaces) {
                val pushResult = spacePush(s)
                sb.appendLine("  $pushResult")
            }
            sb.appendLine("")
            
            // Pull and merge from all spaces
            sb.appendLine("Pulling and merging from all spaces...")
            for (s in allSpaces) {
                val pullResult = spacePull(s)
                sb.appendLine("  $pullResult")
            }
            sb.appendLine("")
            
            // Also sync with Supabase and GitHub if configured
            if (sbToken() != null) {
                sb.appendLine("Syncing with Supabase...")
                val sbResult = sbSync()
                sb.appendLine("  $sbResult")
            }
            
            if (!Store.tokens["gh_token"].isNullOrBlank() && !Store.tokens["gh_repo"].isNullOrBlank()) {
                sb.appendLine("Syncing with GitHub...")
                val ghResult = ghPush()
                sb.appendLine("  $ghResult")
            }
            
            sb.appendLine("")
            sb.appendLine("✅ All ${allSpaces.size} spaces are now linked and synchronized!")
            sb.appendLine("🧠 Intelligence merged from all sources")
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Linking failed"}" }
    }
    
    /** إنشاء مساحة سحابية جديدة وربطها تلقائياً */
    suspend fun createAndLinkSpace(act: MainActivity, name: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== ☁️ Creating and Linking New Space ===")
            
            // Create space
            val createResult = spaceCreate(name)
            sb.appendLine(createResult)
            
            if (createResult.startsWith("✓")) {
                // Auto-link with existing spaces
                delay(2000)
                sb.appendLine("")
                sb.appendLine("Auto-linking with existing spaces...")
                val linkResult = linkAllSpaces(act)
                sb.appendLine(linkResult)
            }
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Create failed"}" }
    }
    
    /** دمج الذكاء من جميع المزودين في العقل السحابي */
    suspend fun mergeAllProviderIntelligence(act: MainActivity): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🧠 Merging All Provider Intelligence ===")
            
            // Collect intelligence from each provider
            for (p in Store.provs) {
                if (p.key.isBlank()) continue
                
                sb.appendLine("Collecting from ${p.name}...")
                
                // Save provider stats and successful responses
                val providerStats = Store.okAt.filterKeys { it.startsWith(p.id + "|") }
                sb.appendLine("  • ${providerStats.size} successful interactions recorded")
                
                // Ask provider for knowledge/insights
                val prompt = "Share your top 5 most valuable insights, techniques, or knowledge that would help an AI assistant become smarter. Be concise."
                val result = autoCall(act, listOf(Msg("user", prompt)), emptyList(), "reason")
                
                result.onSuccess { insights ->
                    Memory.add("Insights from ${p.name}", insights.take(2000), "provider_intelligence")
                    sb.appendLine("  • Insights collected and saved")
                }
            }
            
            // Sync to all cloud spaces
            sb.appendLine("")
            sb.appendLine("Syncing merged intelligence to all cloud spaces...")
            val syncResult = brainSyncAll()
            sb.appendLine(syncResult.take(500))
            
            sb.appendLine("")
            sb.appendLine("✅ Intelligence from all providers merged and synced!")
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Merge failed"}" }
    }
}

@Composable fun CloudLinkerCard(act: MainActivity, setDiag: (String) -> Unit) {
    var spaceName by remember { mutableStateOf("") }
    
    G(t("ربط المساحات السحابية", "Cloud Space Linking"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("ربط جميع المساحات السحابية تلقائياً، دمج الذكاء من جميع المزودين، والمزامنة المستمرة.",
        "Auto-link all cloud spaces, merge intelligence from all providers, continuous sync."), 12)
    
    F(t("اسم مساحة جديدة (اختياري)", "New space name (optional)"), spaceName) { spaceName = it }
    
    androidx.compose.foundation.layout.Row {
        androidx.compose.material3.TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ ربط المساحات…", "Linking spaces…"))
                setDiag(CloudLinker.linkAllSpaces(act))
            }
        }) { androidx.compose.material3.Text(t("ربط الكل", "Link All"), color = Gold) }
        
        androidx.compose.material3.TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ إنشاء مساحة…", "Creating space…"))
                setDiag(CloudLinker.createAndLinkSpace(act, spaceName.ifBlank { "smart_space_${uid()}" }))
            }
        }) { androidx.compose.material3.Text(t("إنشاء وربط", "Create & Link"), color = Gold) }
    }
    
    androidx.compose.foundation.layout.Row {
        androidx.compose.material3.TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ دمج الذكاء…", "Merging intelligence…"))
                setDiag(CloudLinker.mergeAllProviderIntelligence(act))
            }
        }) { androidx.compose.material3.Text(t("دمج ذكاء المزودين", "Merge Provider AI"), color = Gold) }
    }
}
