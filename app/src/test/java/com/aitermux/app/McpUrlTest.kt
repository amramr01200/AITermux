package com.aitermux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The MCP URL field repairs hand-typed addresses instead of silently dropping them. */
class McpUrlTest {
    @Test
    fun missing_h_and_missing_scheme_are_repaired() {
        assertEquals("http://127.0.0.1:8797/mcp", normalizeMcpUrl("ttp://127.0.0.1:8797/mcp"))
        assertEquals("http://127.0.0.1:8797/mcp", normalizeMcpUrl("127.0.0.1:8797/mcp"))
        assertEquals("https://example.com/mcp", normalizeMcpUrl("  https://example.com/mcp  "))
        assertEquals("http://localhost:3000", normalizeMcpUrl("localhost:3000"))
        assertNull(normalizeMcpUrl(""))
        assertNull(normalizeMcpUrl("http://bad host/mcp"))
        assertNull(normalizeMcpUrl("ftp://example.com/x"))
    }
}
