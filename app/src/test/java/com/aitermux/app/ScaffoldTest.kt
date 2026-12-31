package com.aitermux

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for the project scaffolds: what each kind generates, name safety, catalogue wiring, report. */
class ScaffoldTest {

    @Test
    fun every_kind_produces_files_with_non_empty_content_and_relative_paths() {
        for (k in SCAFFOLD_KINDS) {
            val p = scaffoldProject(k, "demo") ?: throw AssertionError("no scaffold for $k")
            assertTrue("$k has files", p.files.isNotEmpty())
            assertEquals("~/proj/demo", p.root)
            for ((rel, body) in p.files) {
                assertTrue("$k/$rel is not empty", body.trim().length > 40)
                assertFalse("$k/$rel absolute", rel.startsWith("/"))
                assertFalse("$k/$rel escapes the root", rel.contains(".."))
            }
        }
    }

    @Test
    fun html_scaffold_is_a_self_contained_page() {
        val f = scaffoldProject("html", "demo")!!.files
        val page = f.getValue("index.html")
        assertTrue(page.startsWith("<!doctype html>"))
        assertTrue(page.contains("<title>demo</title>"))
        assertTrue(page.contains("<style>") && page.contains("<script>"))
        assertFalse("no external assets", page.contains("src=\"http") || page.contains("href=\"http"))
        assertTrue(f.getValue("README.md").contains("index.html"))
    }

    @Test
    fun python_scaffold_has_an_argparse_cli_with_a_main_guard() {
        val f = scaffoldProject("python", "demo")!!.files
        val py = f.getValue("main.py")
        assertTrue(py.contains("import argparse"))
        assertTrue(py.contains("def main() -> int:"))
        assertTrue(py.contains("if __name__ == \"__main__\":"))
        assertTrue(py.contains("raise SystemExit(main())"))
        assertTrue(f.containsKey("requirements.txt"))
    }

    @Test
    fun node_scaffold_has_a_valid_package_json_with_a_start_script() {
        val f = scaffoldProject("node", "demo")!!.files
        val pkg = JSONObject(f.getValue("package.json"))
        assertEquals("demo", pkg.getString("name"))
        assertEquals("node index.js", pkg.getJSONObject("scripts").getString("start"))
        assertTrue(f.getValue("index.js").contains("console.log"))
    }

    @Test
    fun android_scaffold_has_manifest_and_compose_activity() {
        val f = scaffoldProject("android", "demo")!!.files
        val manifest = f.getValue("app/src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("android:label=\"demo\""))
        assertTrue(manifest.contains("android:name=\".MainActivity\""))
        assertTrue(manifest.contains("android.intent.category.LAUNCHER"))
        val act = f.getValue("app/src/main/java/com/example/app/MainActivity.kt")
        assertTrue(act.contains("class MainActivity : ComponentActivity()"))
        assertTrue(act.contains("setContent"))
        assertTrue(f.getValue("settings.gradle.kts").contains("rootProject.name = \"demo\""))
    }

    @Test
    fun unknown_kind_and_unsafe_names_are_rejected() {
        assertNull(scaffoldProject("rust", "demo"))
        assertNull(scaffoldProject("html", "../etc"))
        assertNull(scaffoldProject("html", "a/b"))
        assertNull(scaffoldProject("html", ""))
        assertNull(scaffoldProject("html", ".hidden"))
        assertNull(scaffoldProject("html", "x".repeat(41)))
        assertEquals("my-app", scaffoldSafeName(" My App "))
        assertEquals("demo", scaffoldSafeName(" DEMO "))
    }

    @Test
    fun scaffold_is_in_the_tool_catalogue_and_accepts_a_template_alias() {
        val specs = toolSpecsFrom(toolsPrompt())
        val sp = specs.firstOrNull { it.name == "scaffold" }
        assertNotNull("scaffold is in toolsPrompt()", sp)
        assertEquals(listOf("kind", "name"), sp!!.args)
        val (name, args) = normalizeToolCall(JSONObject("""{"tool":"template","kind":"python","name":"demo"}"""))
        assertEquals("scaffold", name)
        assertEquals("python", args.getString("kind"))
        assertEquals("demo", args.getString("name"))
    }

    @Test
    fun catalogue_keeps_argument_names_when_the_line_has_a_colon_inside_braces() {
        val ws = toolSpecsFrom(toolsPrompt()).first { it.name == "web_search" }
        assertEquals(listOf("query", "source"), ws.args)
    }

    @Test
    fun scaffold_report_lists_written_and_failed_files() {
        val p = scaffoldProject("html", "demo")!!
        val report = scaffoldReport(p, listOf("~/proj/demo/index.html"), listOf("README.md: the owner declined the write"))
        assertTrue(report.contains("scaffolded html at ~/proj/demo (1/2 files)"))
        assertTrue(report.contains("  + ~/proj/demo/index.html"))
        assertTrue(report.contains("  ! README.md: the owner declined the write"))
        assertTrue(report.contains("next: cd ~/proj/demo"))
    }
}
