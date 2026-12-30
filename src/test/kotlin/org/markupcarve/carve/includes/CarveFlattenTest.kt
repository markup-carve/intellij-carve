package org.markupcarve.carve.includes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.markupcarve.carve.CarveConverter
import java.awt.datatransfer.DataFlavor
import java.nio.file.Files
import java.nio.file.Path

/**
 * Flattening a document to one self-contained `.crv`, and what the two actions
 * that do it have to say afterwards.
 */
class CarveFlattenTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun write(relative: String, text: String): Path {
        val file = tmp.root.toPath().resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
        return file
    }

    private fun root(): Path = tmp.root.toPath().toRealPath()

    private fun flatten(document: Path) = CarveConverter.toFlattenedCarve(
        Files.readString(document),
        root(),
        document.toRealPath().toString(),
    )

    @Test
    fun theChildIsMergedInAndTheDirectiveIsGone() {
        write("shared/glossary.crv", "Glossary *body*.\n")
        val doc = write("chapters/ch1.crv", "# Chapter\n\n{{ ../shared/glossary.crv }}\n")

        val result = flatten(doc)
        assertNotNull("flatten returned nothing", result)
        assertTrue("the child is missing: ${result!!.carve}", result.carve.contains("Glossary *body*."))
        assertFalse("the directive survived: ${result.carve}", result.carve.contains("{{"))
    }

    /**
     * The output is SOURCE, not a render. A flattened file someone goes on
     * editing must not carry render-time enrichment, which is why the engine
     * routes this through `renderCarve` rather than the render seam.
     */
    @Test
    fun theOutputIsCarveSourceRatherThanRenderedOutput() {
        write("shared/glossary.crv", "Glossary *body*.\n")
        val doc = write("chapters/ch1.crv", "# Chapter\n\n{{ ../shared/glossary.crv }}\n")

        val carve = flatten(doc)!!.carve
        assertFalse("rendered HTML reached the flattened source: $carve", carve.contains("<p>"))
        // C2-W-035: the 0.2 writer spells a heading with `=`.
        assertTrue(carve, carve.contains("= Chapter"))
    }

    @Test
    fun aTargetItCouldNotReadIsNamedRatherThanDroppedQuietly() {
        val doc = write("chapters/ch1.crv", "{{ ../shared/absent.crv }}\n")

        val result = flatten(doc)!!
        assertEquals(listOf(false), result.dependencies.map { it.resolved })
        val summary = CarveFlattenReport.summary(result)
        assertTrue(summary, summary.contains("not self-contained. 1 include(s) left as written:"))
        assertTrue(summary, summary.contains("the file does not exist"))
        assertNull(CarveFlattenReport.refusal(result))
    }

    @Test
    fun theSummarySaysFormattingIsNormalized() {
        write("shared/glossary.crv", "Glossary.\n")
        val doc = write("chapters/ch1.crv", "{{ ../shared/glossary.crv }}\n")

        val result = flatten(doc)!!
        val summary = CarveFlattenReport.summary(result)
        assertTrue(summary, summary.contains("Merged 1 included file."))
        assertTrue(summary, summary.contains("Formatting is normalized, not preserved."))
    }

    /** The child was read, but nothing of it is in the output. */
    @Test
    fun anIncludeWhoseSectionIsMissingIsNotCountedAsMerged() {
        write("shared/glossary.crv", "Glossary.\n")
        val doc = write("chapters/ch1.crv", "{{ ../shared/glossary.crv #Missing }}\n")

        val result = flatten(doc)!!
        val summary = CarveFlattenReport.summary(result)
        assertFalse(summary, summary.contains("Merged"))
        assertTrue(summary, summary.contains("no heading or block has the id Missing"))
    }

    @Test
    fun anUnexpandedIncludeInsideAMergedFileIsNamed() {
        write("a.crv", "Text.\n\n- item\n\n  {{ absent.crv }}\n")
        val doc = write("main.crv", "{{ a.crv }}\n\n{{ a.crv }}\n")

        val result = flatten(doc)!!
        assertEquals(1, result.merged.size)
        assertEquals(2, result.unexpanded.size)
        val summary = CarveFlattenReport.summary(result)
        assertTrue(summary, summary.contains("Merged 1 included file."))
        assertTrue(summary, summary.contains("\"absent.crv\" was not expanded: the file does not exist"))
    }

    @Test
    fun aLongListOfUnexpandedIncludesIsCut() {
        val doc = write("main.crv", "{{ absent.crv }}\n\n".repeat(150))

        val result = flatten(doc)!!
        assertEquals(150, result.unexpanded.size)
        val summary = CarveFlattenReport.summary(result)
        assertTrue(summary, summary.endsWith("... and 140 more"))
    }

    @Test
    fun footnotesThatCollideAcrossFilesAreRefused() {
        write("child.crv", "Child.[^fn]\n\n[^fn]: Child note\n")
        val doc = write("main.crv", "Parent.[^fn]\n\n[^fn]: Parent note\n\n{{ child.crv }}\n")

        assertNotNull(CarveFlattenReport.refusal(flatten(doc)!!))

        Files.writeString(doc, Files.readString(doc) + "\n{{ absent.crv }}\n")
        val both = CarveFlattenReport.refusal(flatten(doc)!!)!!
        assertTrue(both, both.contains("\"absent.crv\" was not expanded: the file does not exist"))
    }

    /** The engine names only the option here, and a nested path is relative to its own file. */
    @Test
    fun everyUnexpandedIncludeNamesItsTargetAndItsFile() {
        val child = write("sub/child.crv", "{{ leaf.crv @lines:bad }}\n").toRealPath()
        val doc = write("main.crv", "{{ sub/child.crv }}\n\n{{ bad @lines:bad }}\n")

        val (nested, top) = flatten(doc)!!.unexpanded
        assertTrue(nested, nested.contains("leaf.crv") && nested.endsWith("(in $child)"))
        assertTrue(top, top.startsWith("Include \"bad\": ") && !top.contains("(in "))
    }

    @Test
    fun footnotesWithDifferentLabelsAreMerged() {
        write("child.crv", "Child.[^b]\n\n[^b]: Child note\n")
        val doc = write("main.crv", "Parent.[^a]\n\n[^a]: Parent note\n\n{{ child.crv }}\n")

        val result = flatten(doc)!!
        assertNull(CarveFlattenReport.refusal(result))
        assertEquals("Merged 1 included file. Formatting is normalized, not preserved.", CarveFlattenReport.summary(result))
    }

    @Test
    fun aDocumentWithoutIncludesSaysSo() {
        val summary = CarveFlattenReport.summary(flatten(write("main.crv", "Text.\n"))!!)
        assertEquals("No includes to merge; the output is this document as canonical Carve.", summary)
    }

    /**
     * One copy, two destinations: a Carve editor takes the typed flavor, a web
     * box takes plain text, and neither has to be asked which it wanted.
     */
    @Test
    fun theClipboardCarriesTheCarveTypeAndPlainTextAtOnce() {
        val transferable = CarveTransferable("# Chapter\n")

        assertEquals(
            listOf("text/x-carve", DataFlavor.stringFlavor.mimeType.substringBefore(';')),
            transferable.transferDataFlavors.map { it.mimeType.substringBefore(';') },
        )
        assertEquals("# Chapter\n", transferable.getTransferData(CarveTransferable.CARVE_FLAVOR))
        assertEquals("# Chapter\n", transferable.getTransferData(DataFlavor.stringFlavor))
    }

    /** The settled spelling (markup-carve/carve#2050). */
    @Test
    fun theCarveFlavorIsTextXCarve() {
        assertEquals("text/x-carve", CarveTransferable.CARVE_FLAVOR.mimeType.substringBefore(';'))
        assertEquals(String::class.java, CarveTransferable.CARVE_FLAVOR.representationClass)
    }

    @Test
    fun anUnsupportedFlavorIsRefused() {
        val transferable = CarveTransferable("x")
        assertFalse(transferable.isDataFlavorSupported(DataFlavor.imageFlavor))
    }
}
