package org.markupcarve.carve.paste

import com.intellij.codeInsight.editorActions.TextBlockTransferable
import com.intellij.openapi.editor.CaretStateTransferableData
import org.markupcarve.carve.CarveConverter
import org.markupcarve.carve.CarveImportFormat
import java.awt.Image
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.File
import java.io.IOException
import java.nio.file.Path

internal sealed interface TransferContent {
    val plain: String get() = ""
    val isImage: Boolean get() = this is Picture || this is PictureFile
    fun convert(parent: Path, folder: String): String?

    class Html(override val plain: String, private val html: String) : TransferContent {
        /** Block content stands apart from neighboring text; one `<p>` wrapper around inline markup does not. */
        val block: Boolean by lazy {
            val tags = TAG.findAll(html.replace(COMMENT, "")).map { it.groupValues[1].lowercase() }.toList()
            tags.any { it in BLOCK_TAGS } || tags.count { it == "p" } > 1
        }

        override fun convert(parent: Path, folder: String): String? {
            block
            return CarveConverter.importToCarve(html, CarveImportFormat.HTML).getOrNull()
                ?.removeSuffix("\n")?.takeIf { it.isNotBlank() }
        }

        private companion object {
            val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
            val TAG = Regex("<([a-zA-Z][a-zA-Z0-9]*)")
            val BLOCK_TAGS = setOf(
                "address", "article", "aside", "blockquote", "dd", "details", "div", "dl", "dt", "figcaption",
                "figure", "footer", "h1", "h2", "h3", "h4", "h5", "h6", "header", "hr", "li", "main", "nav", "ol",
                "pre", "section", "table", "ul",
            )
        }
    }

    class Cells(override val plain: String, private val rows: List<List<String>>) : TransferContent {
        private companion object {
            const val ALWAYS = "<%\\|*/`[]{}$^@#'\"("
            const val PUNCTUATION = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
        }

        override fun convert(parent: Path, folder: String): String =
            rows.mapIndexed { index, row ->
                val marker = if (index == 0) "|= " else "| "
                row.joinToString("", postfix = "|") { marker + escape(it) + " " }
            }.joinToString("\n")

        // Cells are literal: escape markup openers, mentions, tags and quotes, and break every run of
        // punctuation so no smart sequence (`--`, `...`, `>=`, `==>`, `+-`) forms.
        private fun escape(cell: String) = buildString {
            cell.forEachIndexed { index, char ->
                val next = cell.getOrNull(index + 1)
                if (char in ALWAYS || char in PUNCTUATION && next != null && next in PUNCTUATION) append('\\')
                append(char)
            }
        }
    }

    class Picture(private val image: Image) : TransferContent {
        override fun convert(parent: Path, folder: String) = ImageStore(parent, folder).save(image)
    }

    class PictureFile(private val file: File) : TransferContent {
        override fun convert(parent: Path, folder: String) = ImageStore(parent, folder).copy(file)
    }

    companion object {
        /** In characters, like the IDE's own paste size check; larger clipboards keep the default paste. */
        const val LIMIT = 1 shl 20

        private val extensions = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "avif")

        fun imageFile(file: File): PictureFile? =
            if (file.extension.lowercase() in extensions && file.isFile) PictureFile(file) else null

        fun read(data: Transferable): TransferContent? = try {
            readFlavors(data)
        } catch (_: IOException) {
            null
        } catch (_: UnsupportedFlavorException) {
            null
        } catch (_: IllegalStateException) {
            null
        }

        private fun readFlavors(data: Transferable): TransferContent? {
            // Native rich copies carry a styled HTML preformatted block for external applications.
            if (data is TextBlockTransferable || data.isDataFlavorSupported(CaretStateTransferableData.FLAVOR)) return null
            if (data.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                val files = data.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>
                return (files?.singleOrNull() as? File)?.let(::imageFile)
            }
            val plain = if (data.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                (data.getTransferData(DataFlavor.stringFlavor) as? String).orEmpty()
                    .replace("\r\n", "\n").replace('\r', '\n')
            } else ""
            if (plain.length > LIMIT) return null
            cells(plain)?.let { return it }
            if (data.isDataFlavorSupported(DataFlavor.imageFlavor)) {
                val image = data.getTransferData(DataFlavor.imageFlavor) as? Image
                if (image != null) return Picture(image)
            }
            val flavors = data.transferDataFlavors.filter { it.isMimeTypeEqual("text/html") }
            val flavor = flavors.firstOrNull { it.getParameter("document") == "fragment" }
                ?: flavors.firstOrNull() ?: return null
            val html = flavor.getReaderForText(data).use { reader ->
                val buffer = CharArray(LIMIT + 1)
                var length = 0
                while (length <= LIMIT) {
                    val read = reader.read(buffer, length, buffer.size - length)
                    if (read < 0) break
                    length += read
                }
                if (length > LIMIT) return null
                String(buffer, 0, length)
            }
            return if (html.isBlank()) null else Html(plain, html)
        }

        private fun cells(plain: String): Cells? {
            if ('\t' !in plain) return null
            val rows = plain.removeSuffix("\n").split('\n').map { it.split('\t') }
            if (rows.first().size < 2 || rows.any { it.size != rows.first().size }) return null
            if (rows.all { row -> row.all { it.isBlank() } }) return null
            return Cells(plain, rows)
        }
    }
}
