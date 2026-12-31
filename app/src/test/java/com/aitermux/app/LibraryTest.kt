package com.aitermux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Tests for the bundled provider library (pure parsing and merging). */
class LibraryTest {
    private val sample = """{"provs":[{"id":"p1","name":"P","url":"https://x.test/v1","key":"k","kind":"openai","models":["m1","m2"],"old":["o1"],"onlyFree":false,"start":""},{"id":"p2","name":"Bad","url":"","kind":"openai","models":[]}],"tools":[{"id":"t1","name":"T","url":"cmd:t","key":""}]}"""

    @Test
    fun parses_providers_models_and_tools_and_skips_blank_urls() {
        val l = parseLibrary(sample)
        assertEquals(listOf("https://x.test/v1"), l.provs.map { it.url })
        assertEquals(listOf("m1", "m2"), l.provs[0].models)
        assertEquals(listOf("o1"), l.provs[0].old)
        assertEquals(2, l.models)
        assertEquals("cmd:t", l.tools[0].url)
        assertTrue(parseLibrary("not json").provs.isEmpty())
        assertTrue(parseLibrary("{}").tools.isEmpty())
    }

    @Test
    fun delta_keeps_existing_urls_untouched() {
        val l = parseLibrary(sample)
        val d = libraryDelta(l, setOf("https://x.test/v1"), setOf("cmd:t"))
        assertTrue(d.provs.isEmpty() && d.tools.isEmpty())
        val d2 = libraryDelta(l, emptySet(), emptySet())
        assertEquals(1, d2.provs.size)
        assertEquals(1, d2.tools.size)
        assertEquals(2, d2.models)
    }

    @Test
    fun bundled_asset_is_valid_and_has_the_expected_shape() {
        val f = listOf(File("src/main/assets/library.json"), File("app/src/main/assets/library.json")).firstOrNull { it.exists() }
        assertTrue("library.json not found from the test working dir", f != null)
        val l = parseLibrary(f!!.readText())
        assertEquals(28, l.provs.size)
        assertEquals(14, l.tools.size)
        assertTrue("has models", l.models > 1000)
        assertTrue(l.provs.any { it.url.contains("11434") })
        assertTrue(l.provs.all { it.url.isNotBlank() && it.kind.isNotBlank() })
        assertTrue(l.provs.all { it.kind in setOf("openai", "ollama", "kilo", "termux") })
    }
}
