package com.aitermux

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * نظام تجديد المفاتيح تلقائياً:
 * - عند انتهاء مفتاح مزود، يُنشئ بريد مهمل
 * - يسجل في الخدمة تلقائياً
 * - يجلب مفتاح جديد ويحدّث المزود
 */
object TokenRenewer {
    
    /** تجديد مفتاح مزود تلقائياً باستخدام بريد مهمل */
    suspend fun renewProviderKey(act: MainActivity, provider: Prov): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🔑 Renewing Key for ${provider.name} ===")
            
            // 1. Create temp email
            sb.appendLine("Creating temporary email...")
            val mailAddr = TempMail.address.value.ifBlank { Store.tokens["mail_address"] ?: "" }
            
            if (mailAddr.isBlank()) {
                // Try Guerrilla Mail as backup
                val gmResult = gmNew()
                if (gmResult.contains("error")) {
                    return@runCatching "⚠️ Cannot create temp email. Open 'Temp inbox' screen first."
                }
            }
            
            val email = mailAddr.ifBlank { Store.tokens["gm_email"] ?: "" }
            if (email.isBlank()) return@runCatching "error: No email available"
            
            sb.appendLine("Using email: $email")
            
            // 2. Generate strong password
            val password = uid() + uid().uppercase() + "Aa1!"
            
            // 3. Try to register/get new key based on provider
            val newKey = when {
                "openrouter" in provider.url.lowercase() -> registerOpenRouter(act, email, password)
                "groq" in provider.url.lowercase() -> registerGroq(act, email, password)
                "anthropic" in provider.url.lowercase() -> registerAnthropic(act, email, password)
                "openai" in provider.url.lowercase() -> registerOpenAI(act, email, password)
                "huggingface" in provider.url.lowercase() -> registerHuggingFace(act, email, password)
                else -> tryGenericRegistration(act, provider, email, password)
            }
            
            if (newKey.isNotBlank()) {
                // Update provider with new key
                val idx = Store.provs.indexOfFirst { it.id == provider.id }
                if (idx >= 0) {
                    Store.provs[idx] = provider.copy(key = newKey)
                    Store.save()
                    sb.appendLine("✅ Key renewed successfully!")
                    sb.appendLine("New key saved for ${provider.name}")
                }
            } else {
                sb.appendLine("⚠️ Could not renew key automatically")
                sb.appendLine("Consider adding a manual key or switching to free provider")
            }
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Renewal failed"}" }
    }
    
    private suspend fun registerOpenRouter(act: MainActivity, email: String, password: String): String {
        val signupUrl = "https://openrouter.ai/auth/signup"
        val body = JSONObject().put("email", email).put("password", password).toString()
        
        val (code, resp) = Api.call("POST", signupUrl, "", body)
        if (code in 200..299) {
            // Wait for confirmation email
            delay(10000)
            val confirmLink = TempMail.links().firstOrNull { "openrouter" in it && ("confirm" in it || "verify" in it) }
            if (confirmLink != null) {
                Api.call("GET", confirmLink)
                delay(3000)
            }
            
            // Login and get API key
            val loginResp = Api.call("POST", "https://openrouter.ai/auth/login", "", 
                JSONObject().put("email", email).put("password", password).toString())
            
            // Extract API key from response or settings
            val settingsResp = Api.call("GET", "https://openrouter.ai/api/v1/settings", "")
            return runCatching {
                JSONObject(settingsResp.second).optString("apiKey")
            }.getOrDefault("")
        }
        return ""
    }
    
    private suspend fun registerGroq(act: MainActivity, email: String, password: String): String {
        val signupUrl = "https://console.groq.com/api/auth/signup"
        val body = JSONObject().put("email", email).put("password", password).toString()
        
        val (code, resp) = Api.call("POST", signupUrl, "", body)
        if (code in 200..299) {
            delay(10000)
            val confirmLink = TempMail.links().firstOrNull { "groq" in it }
            confirmLink?.let { Api.call("GET", it) }
            
            val loginResp = Api.call("POST", "https://console.groq.com/api/auth/login", "",
                JSONObject().put("email", email).put("password", password).toString())
            
            return runCatching {
                val j = JSONObject(loginResp.second)
                j.optString("apiKey") ?: j.optString("api_key")
            }.getOrDefault("")
        }
        return ""
    }
    
    private suspend fun registerAnthropic(act: MainActivity, email: String, password: String): String {
        val signupUrl = "https://console.anthropic.com/api/auth/signup"
        val body = JSONObject().put("email", email).put("password", password).toString()
        
        val (code, resp) = Api.call("POST", signupUrl, "", body)
        if (code in 200..299) {
            delay(10000)
            val confirmLink = TempMail.links().firstOrNull { "anthropic" in it }
            confirmLink?.let { Api.call("GET", it) }
            
            val loginResp = Api.call("POST", "https://console.anthropic.com/api/auth/login", "",
                JSONObject().put("email", email).put("password", password).toString())
            
            return runCatching {
                val j = JSONObject(loginResp.second)
                j.optString("apiKey") ?: j.optString("api_key")
            }.getOrDefault("")
        }
        return ""
    }
    
    private suspend fun registerOpenAI(act: MainActivity, email: String, password: String): String {
        val signupUrl = "https://api.openai.com/v1/auth/signup"
        val body = JSONObject().put("email", email).put("password", password).toString()
        
        val (code, resp) = Api.call("POST", signupUrl, "", body)
        if (code in 200..299) {
            delay(10000)
            val confirmLink = TempMail.links().firstOrNull { "openai" in it }
            confirmLink?.let { Api.call("GET", it) }
            
            val loginResp = Api.call("POST", "https://api.openai.com/v1/auth/login", "",
                JSONObject().put("email", email).put("password", password).toString())
            
            return runCatching {
                val j = JSONObject(loginResp.second)
                j.optString("apiKey") ?: j.optString("api_key")
            }.getOrDefault("")
        }
        return ""
    }
    
    private suspend fun registerHuggingFace(act: MainActivity, email: String, password: String): String {
        val signupUrl = "https://huggingface.co/api/login"
        val body = JSONObject().put("username", uid()).put("password", password).put("email", email).toString()
        
        val (code, resp) = Api.call("POST", signupUrl, "", body)
        if (code in 200..299) {
            delay(10000)
            val confirmLink = TempMail.links().firstOrNull { "huggingface" in it }
            confirmLink?.let { Api.call("GET", it) }
            
            val loginResp = Api.call("POST", "https://huggingface.co/api/login", "",
                JSONObject().put("username", Store.tokens["hf_username"] ?: uid()).put("password", password).toString())
            
            return runCatching {
                val j = JSONObject(loginResp.second)
                j.optString("accessToken") ?: j.optString("token")
            }.getOrDefault("")
        }
        return ""
    }
    
    private suspend fun tryGenericRegistration(act: MainActivity, provider: Prov, email: String, password: String): String {
        // Try generic API registration patterns
        val baseUrl = provider.url.trimEnd('/')
        val possibleEndpoints = listOf(
            "$baseUrl/auth/signup",
            "$baseUrl/api/signup",
            "$baseUrl/register",
            "$baseUrl/v1/signup"
        )
        
        for (endpoint in possibleEndpoints) {
            val body = JSONObject().put("email", email).put("password", password).toString()
            val (code, resp) = Api.call("POST", endpoint, "", body)
            
            if (code in 200..299) {
                return runCatching {
                    val j = JSONObject(resp)
                    j.optString("apiKey") ?: j.optString("api_key") ?: j.optString("token") ?: j.optString("key")
                }.getOrDefault("")
            }
        }
        return ""
    }
    
    /** فحص جميع المزودين وتجديد المفاتيح المنتهية */
    suspend fun checkAndRenewAll(act: MainActivity): String = withContext(Dispatchers.IO) {
        runCatching {
            val sb = StringBuilder()
            sb.appendLine("=== 🔍 Checking All Provider Keys ===")
            
            var renewed = 0
            var failed = 0
            
            for (p in Store.provs.toList()) {
                if (p.key.isBlank()) continue
                
                val badCount = Store.bad.filterKeys { it.startsWith(p.id + "|") }.size
                val okCount = Store.okAt.filterKeys { it.startsWith(p.id + "|") }.size
                
                if (badCount > 3 || (okCount > 0 && badCount > okCount)) {
                    sb.appendLine("\n⚠️ ${p.name}: $badCount errors, $okCount successes - attempting renewal...")
                    
                    val result = renewProviderKey(act, p)
                    if (result.contains("✅")) {
                        renewed++
                    } else {
                        failed++
                    }
                    sb.appendLine(result.take(200))
                }
            }
            
            sb.appendLine("\n=== Summary ===")
            sb.appendLine("Renewed: $renewed")
            sb.appendLine("Failed: $failed")
            
            sb.toString()
        }.getOrElse { "error: ${it.message ?: "Check failed"}" }
    }
}

@Composable fun TokenRenewerCard(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("تجديد المفاتيح تلقائياً", "Auto Key Renewal"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("عند انتهاء مفتاح مزود، يُنشئ بريد مهمل ويسجل تلقائياً للحصول على مفتاح جديد.",
        "When a provider key expires, creates a temp email and auto-registers for a new key."), 12)
    
    androidx.compose.foundation.layout.Row {
        androidx.compose.material3.TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ فحص المفاتيح وتجديدها…", "Checking and renewing keys…"))
                setDiag(TokenRenewer.checkAndRenewAll(act))
            }
        }) { androidx.compose.material3.Text(t("فحص وتجديد الكل", "Check & Renew All"), color = Gold) }
    }
}
