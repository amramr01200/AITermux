package com.aitermux

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** Minimal MCP client (Streamable HTTP): initialize, tools/list, tools/call. Works with DS-Bot and any MCP server. */
object Mcp {
    data class Tool(val name: String, val desc: String, val schema: String)

    val tools = HashMap<String, List<Tool>>()
    private val sessions = HashMap<String, String>()

    /** Servers are stored as "name\turl\ttoken". */
    fun servers(): List<Triple<String, String, String>> = Store.mcpServers.mapNotNull { l ->
        val p = l.split('\t'); if (p.size >= 2) Triple(p[0], p[1], p.getOrElse(2) { "" }) else null
    }

    private fun headers(token: String, session: String?): Map<String, String> {
        val h = HashMap<String, String>()
        h["Content-Type"] = "application/json"
        h["Accept"] = "application/json, text/event-stream"
        if (token.isNotBlank()) h["Authorization"] = "Bearer $token"
        if (session != null) h["Mcp-Session-Id"] = session
        return h
    }

    /** The JSON-RPC answer may be plain JSON or a server-sent-event stream; take the last JSON object. */
    private fun parseBody(b: String): JSONObject? {
        val t = b.trim()
        if (t.startsWith("{")) return runCatching { JSONObject(t) }.getOrNull()
        val last = t.lines().filter { it.startsWith("data:") }.map { it.removePrefix("data:").trim() }.lastOrNull { it.startsWith("{") } ?: return null
        return runCatching { JSONObject(last) }.getOrNull()
    }

    private fun rpc(name: String, url: String, token: String, method: String, params: JSONObject, notify: Boolean = false): JSONObject? {
        val body = JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params)
        if (!notify) body.put("id", System.nanoTime() % 100000)
        val (code, resp, hdr) = Api.callHR("POST", url, headers(token, sessions[name]), body.toString())
        if (method == "initialize") hdr["mcp-session-id"]?.let { sessions[name] = it }
        if (notify) return JSONObject()
        if (code !in 200..299) error("HTTP $code: " + resp.take(160))
        val j = parseBody(resp) ?: error("empty / unreadable reply")
        j.optJSONObject("error")?.let { error(it.optString("message", it.toString())) }
        return j.optJSONObject("result") ?: JSONObject()
    }

    private fun init(name: String, url: String, token: String) {
        sessions.remove(name)
        rpc(name, url, token, "initialize", JSONObject().put("protocolVersion", "2025-03-26").put("capabilities", JSONObject()).put("clientInfo", JSONObject().put("name", "AI+Termux").put("version", "1.0")))
        runCatching { rpc(name, url, token, "notifications/initialized", JSONObject(), notify = true) }
    }

    /** Connects and lists the server's tools. */
    suspend fun refresh(name: String): String = withContext(Dispatchers.IO) {
        val s = servers().firstOrNull { it.first == name } ?: return@withContext "✗ not found"
        runCatching {
            init(s.first, s.second, s.third)
            val r = rpc(s.first, s.second, s.third, "tools/list", JSONObject()) ?: JSONObject()
            val arr = r.optJSONArray("tools") ?: JSONArray()
            tools[name] = (0 until arr.length()).map { val o = arr.getJSONObject(it); Tool(o.optString("name"), o.optString("description"), o.optJSONObject("inputSchema")?.toString() ?: "{}") }
            "✓ " + name + ": " + tools[name]!!.size + " " + t("أداة", "tools") + "\n" + tools[name]!!.take(25).joinToString("\n") { "• " + it.name }
        }.getOrElse { "✗ " + name + ": " + (it.message ?: "") }
    }

    suspend fun ensureLoaded() { for (s in servers()) if (tools[s.first] == null) refresh(s.first) }

    suspend fun call(name: String, tool: String, args: JSONObject): String = withContext(Dispatchers.IO) {
        val s = servers().firstOrNull { it.first == name } ?: return@withContext "error: unknown MCP server '$name'"
        runCatching {
            if (sessions[name] == null) init(s.first, s.second, s.third)
            val r = try { rpc(s.first, s.second, s.third, "tools/call", JSONObject().put("name", tool).put("arguments", args)) }
            catch (e: Exception) { init(s.first, s.second, s.third); rpc(s.first, s.second, s.third, "tools/call", JSONObject().put("name", tool).put("arguments", args)) }
            val content = r?.optJSONArray("content")
            if (content == null) r.toString() else (0 until content.length()).joinToString("\n") { content.getJSONObject(it).optString("text", content.getJSONObject(it).toString()) }
        }.getOrElse { "error: " + (it.message ?: "") }
    }

    fun toolListForPrompt(): String = servers().flatMap { s -> (tools[s.first] ?: emptyList()).map { s.first + ":" + it.name + " — " + it.desc.take(100).replace('\n', ' ') + " schema=" + it.schema.take(160) } }.take(40).joinToString("\n")
}

/** Repairs a hand-typed MCP URL: adds the missing h in "ttp://", adds http:// when absent; null when unusable. */
fun normalizeMcpUrl(raw: String): String? {
    var s = raw.trim()
    if (s.isEmpty()) return null
    if (s.startsWith("ttp://", ignoreCase = true)) s = "h" + s
    if (!s.contains("://")) s = "http://" + s
    return if (Regex("^https?://[A-Za-z0-9.\\-]+(:\\d{1,5})?(/\\S*)?$").matches(s)) s else null
}
