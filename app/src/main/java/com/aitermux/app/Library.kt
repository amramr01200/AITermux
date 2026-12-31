package com.aitermux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The provider/tool library bundled in assets/library.json (providers, models and tools). */
const val LIBRARY_ASSET = "library.json"
const val LIBRARY_TOKEN = "lib_bundled_v1"

data class LibImport(val provs: List<Prov>, val tools: List<Tool>) {
    val models: Int get() = provs.sumOf { it.models.size }
}

/** Parses the bundled library JSON (pure: no Android objects). Entries with a blank url are skipped. */
fun parseLibrary(json: String): LibImport {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return LibImport(emptyList(), emptyList())
    val ps = ArrayList<Prov>()
    val ts = ArrayList<Tool>()
    root.optJSONArray("provs")?.let { a ->
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isBlank()) continue
            fun arr(k: String): List<String> = o.optJSONArray(k)?.let { m -> (0 until m.length()).map { m.optString(it) } } ?: emptyList()
            ps.add(Prov(o.optString("id", uid()), o.optString("name", url), url, o.optString("key"),
                o.optString("kind", "openai").ifBlank { "openai" }, arr("models"), arr("old"),
                o.optBoolean("onlyFree", false), o.optString("start")))
        }
    }
    root.optJSONArray("tools")?.let { a ->
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isBlank()) continue
            ts.add(Tool(o.optString("id", uid()), o.optString("name", url), url, o.optString("key")))
        }
    }
    return LibImport(ps, ts)
}

/** Only the entries whose url is not already in the library (keeps the owner's own providers intact). */
fun libraryDelta(lib: LibImport, haveProvUrls: Set<String>, haveToolUrls: Set<String>): LibImport =
    LibImport(lib.provs.filter { it.url !in haveProvUrls }, lib.tools.filter { it.url !in haveToolUrls })

/** Reads assets/library.json once per install and merges its providers, models and tools into the app library. */
suspend fun importBundledLibrary(act: MainActivity): String {
    if (Store.tokens[LIBRARY_TOKEN] == "1") return "– " + t("المكتبة المضمّنة مستوردة بالفعل", "bundled library already imported")
    val text = withContext(Dispatchers.IO) { runCatching { act.assets.open(LIBRARY_ASSET).bufferedReader().use { it.readText() } }.getOrNull() }
        ?: return "✗ " + t("ملف المكتبة غير موجود داخل التطبيق", "library asset missing")
    val lib = withContext(Dispatchers.Default) { parseLibrary(text) }
    val d = libraryDelta(lib, Store.provs.map { it.url }.toSet(), Store.tools.map { it.url }.toSet())
    Store.provs.addAll(d.provs)
    Store.tools.addAll(d.tools)
    Store.tokens[LIBRARY_TOKEN] = "1"
    Store.save()
    return "✓ " + t("المكتبة المضمّنة: ", "Bundled library: ") + "+" + d.provs.size + " " + t("مزود", "providers") +
        " · +" + d.tools.size + " " + t("أداة", "tools") + " · " + d.models + " " + t("نموذج", "models")
}
