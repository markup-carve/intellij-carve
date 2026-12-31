package org.markupcarve.carve.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import java.nio.file.Files

class NodeLocatorTest {

    @Test
    fun `explicit interpreter precedes IDE interpreter and PATH`() {
        val dir = Files.createTempDirectory("carve-node-order")
        val explicit = Files.createFile(dir.resolve("explicit"))
        val ide = Files.createFile(dir.resolve("ide"))
        val pathNode = Files.createFile(dir.resolve("node"))
        listOf(explicit, ide, pathNode).forEach { it.toFile().setExecutable(true) }
        assertEquals(explicit.toString(), NodeLocator.select(explicit.toString(), ide.toString(), dir.toString()))
        assertEquals(ide.toString(), NodeLocator.select(null, ide.toString(), dir.toString()))
        assertEquals(ide.toString(), NodeLocator.select("/missing/node", ide.toString(), dir.toString()))
        assertEquals(pathNode.toString(), NodeLocator.select(null, "/missing/node", dir.toString()))
        assertNull(NodeLocator.select(null, "/missing/node", null))
    }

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

    @Test
    fun `the minimum includes the minor version`() {
        fun tooOld(output: String) = NodeLocator.parseVersion(output)!! < NodeLocator.MIN_VERSION
        assertTrue(tooOld("v18.20.8\n"))
        assertTrue(tooOld("v20.18.3\n"))
        assertFalse(tooOld("v20.19.0\n"))
        assertFalse(tooOld("v22.0.0\n"))
        assertFalse(tooOld("v24.0.0-nightly20250101\n"))
        assertEquals("${NodeLocator.MIN_VERSION.major}.${NodeLocator.MIN_VERSION.minor}", NodeLocator.MIN_VERSION_TEXT)
    }

    @Test
    fun `an old Node is named with its version`() {
        assumeFalse(System.getProperty("os.name").lowercase().contains("win"))
        fun node(version: String) = Files.createTempFile("node", "").toFile().apply {
            writeText("#!/bin/sh\necho $version\n")
            setExecutable(true)
        }.path
        val reason = NodeLocator.tooOldReason(node("v20.18.3")).orEmpty()
        assertTrue(reason, reason.startsWith("Node.js 20.18.3 at ") && "20.19 or newer" in reason)
        assertNull(NodeLocator.tooOldReason(node("v20.19.0")))
        assertNull(NodeLocator.tooOldReason("/nonexistent/node"))
    }

    @Test
    fun `a version part out of range yields no version`() {
        assertNull(NodeLocator.parseVersion("v20.99999999999.0"))
        assertNull(NodeLocator.parseVersion("v20.256.0"))
    }
}
