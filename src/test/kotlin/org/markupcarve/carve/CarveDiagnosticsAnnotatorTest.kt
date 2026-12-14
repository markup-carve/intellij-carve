package org.markupcarve.carve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.markupcarve.carve.diagnostics.CarveDiagnosticsAnnotator

class CarveDiagnosticsAnnotatorTest {
    @Test fun bundledEngineReportsLintSeverityAndByteRange() {
        val findings = CarveDiagnosticsAnnotator().doAnnotate("é [missing][]\n")
        val reference = findings.first { it.code == "unresolved-reference-link" }
        assertEquals("warning", reference.severity)
        assertTrue(reference.message.contains("[missing][]"))
        assertEquals(2, reference.range.startOffset)
        assertEquals(13, reference.range.endOffset)
    }
}
