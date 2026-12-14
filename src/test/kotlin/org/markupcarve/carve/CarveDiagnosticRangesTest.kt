package org.markupcarve.carve

import org.junit.Assert.assertEquals
import org.junit.Test
import org.markupcarve.carve.diagnostics.CarveDiagnosticRanges

class CarveDiagnosticRangesTest {
    @Test fun convertsUtf8BytesToUtf16EditorOffsets() {
        val source = "aé😀z"
        assertEquals(1, CarveDiagnosticRanges.convert(source, 1, 3).startOffset)
        assertEquals(2, CarveDiagnosticRanges.convert(source, 1, 3).endOffset)
        assertEquals(2, CarveDiagnosticRanges.convert(source, 3, 7).startOffset)
        assertEquals(4, CarveDiagnosticRanges.convert(source, 3, 7).endOffset)
        assertEquals(5, CarveDiagnosticRanges.convert(source, 7, 100).endOffset)
    }
}
