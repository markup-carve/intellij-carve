package org.markupcarve.carve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.markupcarve.carve.diagnostics.CarveDiagnosticsAnnotator
import org.markupcarve.carve.diagnostics.CollectedCarveText

class CarveDiagnosticsAnnotatorTest {
    @Test fun bundledEngineReportsLintSeverityAndByteRange() {
        val findings = CarveDiagnosticsAnnotator().doAnnotate(CollectedCarveText("é [missing][]\n", false))
        val reference = findings.first { it.code == "unresolved-reference-link" }
        assertEquals("warning", reference.severity)
        assertTrue(reference.message.contains("[missing][]"))
        assertEquals(2, reference.range.startOffset)
        assertEquals(13, reference.range.endOffset)
    }
    @Test fun honorsUpgradeMode() {
        val annotator = CarveDiagnosticsAnnotator()
        assertTrue(annotator.doAnnotate(CollectedCarveText("_old_\n", false)).none { it.code == "deprecated-bare-underline" })
        assertTrue(annotator.doAnnotate(CollectedCarveText("_old_\n", true)).any { it.code == "deprecated-bare-underline" })
    }

    @Test fun doesNotReportTheMissingResolverOfItsOwnRun() {
        val findings = CarveDiagnosticsAnnotator().doAnnotate(CollectedCarveText("{{ a.crv }}\n\n[missing][]\n", false))
        assertEquals(listOf("unresolved-reference-link"), findings.map { it.code })
    }

    @Test fun mapsGeneratedReferenceVariants() {
        val prefixes = listOf("", "é ", "😀 ", "> ")
        val source = buildString {
            repeat(1024) { index ->
                append(prefixes[index % prefixes.size])
                append("[missing$index][]\n")
            }
        }
        val findings = CarveDiagnosticsAnnotator().doAnnotate(CollectedCarveText(source, false))
            .filter { it.code == "unresolved-reference-link" }
        assertEquals(1024, findings.size)
        findings.forEachIndexed { index, diagnostic ->
            assertEquals("[missing$index][]", source.substring(diagnostic.range.startOffset, diagnostic.range.endOffset))
        }
    }

}
