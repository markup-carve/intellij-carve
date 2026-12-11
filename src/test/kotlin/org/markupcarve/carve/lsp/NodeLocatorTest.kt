package org.markupcarve.carve.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NodeLocatorTest {

    @Test
    fun `reads the major from node --version output`() {
        assertEquals(18, NodeLocator.parseMajor("v18.19.1\n"))
        assertEquals(22, NodeLocator.parseMajor("v22.22.2"))
        assertEquals(20, NodeLocator.parseMajor("20.0.0"))
    }

    @Test
    fun `unreadable output yields no version`() {
        assertNull(NodeLocator.parseMajor(""))
        assertNull(NodeLocator.parseMajor("node: command not found"))
    }

    @Test
    fun `a missing binary yields no version instead of throwing`() {
        assertNull(NodeLocator.majorVersion("/nonexistent/node"))
    }
}
