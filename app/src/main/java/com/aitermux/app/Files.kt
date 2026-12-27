package com.aitermux

import android.content.Context

val TEXT_EXT = setOf("txt", "md", "json", "csv", "tsv", "log", "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "html", "htm", "css", "xml", "yml", "yaml", "toml", "ini", "cfg",
    "conf", "sh", "bash", "c", "h", "cpp", "hpp", "cs", "go", "rs", "php", "rb", "swift", "sql", "gradle", "properties", "tex", "srt", "env", "bat", "ps1", "lua", "r")

/** Reads an attachment as text: plain text / code, .docx (zip + XML) and PDF (PdfBox). Null = not readable as text. */
fun readAttachment(ctx: Context, a: Att): String? {
    val ext = a.name.substringAfterLast('.', "").lowercase()
    return when {
        a.mime.startsWith("text") || ext in TEXT_EXT || a.mime == "application/json" || a.mime == "application/xml" -> String(a.bytes)
        ext == "docx" || a.mime.contains("wordprocessingml") -> runCatching { docxText(a.bytes) }.getOrNull()
        ext == "pptx" || a.mime.contains("presentationml") -> runCatching { pptxText(a.bytes) }.getOrNull()
        ext == "xlsx" || a.mime.contains("spreadsheetml") -> runCatching { xlsxText(a.bytes) }.getOrNull()
        ext == "pdf" || a.mime == "application/pdf" -> runCatching { pdfText(ctx, a.bytes) }.getOrNull()
        else -> null
    }
}

fun docxText(b: ByteArray): String {
    java.util.zip.ZipInputStream(b.inputStream()).use { z ->
        var e = z.nextEntry
        while (e != null) {
            if (e.name == "word/document.xml") {
                val xml = String(z.readBytes())
                return xml.replace("</w:p>", "\n").replace(Regex("<[^>]+>"), "")
                    .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
            }
            e = z.nextEntry
        }
    }
    return ""
}

/** Every slideN.xml's text runs, slide by slide, in order (ooxml stores each slide as its own numbered file). */
fun pptxText(b: ByteArray): String {
    val slides = HashMap<Int, String>()
    java.util.zip.ZipInputStream(b.inputStream()).use { z ->
        var e = z.nextEntry
        while (e != null) {
            val m = Regex("ppt/slides/slide(\\d+)\\.xml$").find(e.name)
            if (m != null) {
                val xml = String(z.readBytes())
                val text = Regex("<a:t>(.*?)</a:t>").findAll(xml).joinToString(" ") { it.groupValues[1] }
                    .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
                slides[m.groupValues[1].toInt()] = text
            }
            e = z.nextEntry
        }
    }
    return slides.toSortedMap().entries.joinToString("\n\n") { "Slide ${it.key}: ${it.value}" }
}

/** Reads the shared-string table and every worksheet's cells (by their <v> values, resolving shared-string indices),
 * and renders each sheet as a simple tab-separated text grid — enough for a model to read the data. */
fun xlsxText(b: ByteArray): String {
    val entries = HashMap<String, ByteArray>()
    java.util.zip.ZipInputStream(b.inputStream()).use { z ->
        var e = z.nextEntry
        while (e != null) { entries[e.name] = z.readBytes(); e = z.nextEntry }
    }
    val shared = entries["xl/sharedStrings.xml"]?.let { String(it) }?.let { xml ->
        Regex("(?s)<si>(.*?)</si>").findAll(xml).map { si ->
            Regex("<t[^>]*>(.*?)</t>").findAll(si.groupValues[1]).joinToString("") { it.groupValues[1] }
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        }.toList()
    } ?: emptyList()
    val sheets = entries.keys.filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }.sorted()
    val out = StringBuilder()
    for (sheetPath in sheets.take(5)) {
        val xml = String(entries[sheetPath]!!)
        out.append("Sheet ").append(sheetPath.substringAfterLast('/')).append(":\n")
        val rows = Regex("(?s)<row[^>]*>(.*?)</row>").findAll(xml)
        var rowN = 0
        for (row in rows) {
            if (++rowN > 500) break
            val cells = Regex("(?s)<c[^>]*?(?:\\s+t=\"(\\w+)\")?[^>]*>(?:<f>.*?</f>)?(?:<v>(.*?)</v>)?</c>").findAll(row.groupValues[1])
            val line = cells.joinToString("\t") { c ->
                val type = c.groupValues[1]; val v = c.groupValues[2]
                if (v.isBlank()) "" else if (type == "s") shared.getOrNull(v.toIntOrNull() ?: -1) ?: "" else v
            }
            if (line.isNotBlank()) out.append(line).append("\n")
        }
        out.append("\n")
    }
    return out.toString().trim().ifBlank { "(empty spreadsheet or unsupported format)" }
}

fun pdfText(ctx: Context, b: ByteArray): String {
    com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx)
    return com.tom_roush.pdfbox.pdmodel.PDDocument.load(b.inputStream()).use { d -> com.tom_roush.pdfbox.text.PDFTextStripper().getText(d) }
}

/** When the chosen model cannot read images, a working vision model from the library describes them first. */
suspend fun describeImages(act: MainActivity, imgs: List<String>): Pair<String, String>? {
    Fresh.prepare()
    val cand = Store.provs.filter { it.kind != "claudecode" && it.kind != "opencode" && it.kind != "kilo" && it.kind != "dify" }
        .flatMap { p -> p.models.map { Route(p, it, isFreeRoute(p, it), listOf(0)) } }
        .filter { isVision(it.m) && !Fresh.stale(it.m) && Health.tier(it.key) != 2 }
        .sortedWith(compareBy<Route>({ if (it.free) 0 else 1 }, { Health.tier(it.key) }))
    for (r in cand.take(3)) {
        val res = callRoute(act, r.p, r.m, listOf(Msg("user", "Describe this image in detail and transcribe any visible text. Be precise.")), imgs)
        Health.record(r.p, r.m, res)
        if (res.isSuccess) return Pair(r.p.name + " · " + r.m, res.getOrThrow())
    }
    return null
}
