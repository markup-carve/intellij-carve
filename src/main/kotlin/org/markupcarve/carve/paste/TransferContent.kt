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
        override fun convert(parent: Path, folder: String): String? =
            CarveConverter.importToCarve(html, CarveImportFormat.HTML).getOrNull()
                ?.removeSuffix("\n")?.takeIf { it.isNotBlank() }
    }

    class Cells(override val plain: String, private val rows: List<List<String>>) : TransferContent {
        override fun convert(parent: Path, folder: String): String =
            rows.mapIndexed { index, row ->
                val marker = if (index == 0) "|= " else "| "
                row.joinToString("", postfix = "|") { marker + escape(it) + " " }
            }.joinToString("\n")

        // Cells are literal: escape markup openers and the smart punctuation the renderer would rewrite.
        private fun escape(cell: String) = buildString {
            cell.forEachIndexed { index, char ->
                val next = cell.getOrNull(index + 1)
                if (char in "<%\\|*/`[]{}$^@#'\"(" || (char == '-' || char == '.') && next == char) append('\\')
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
        /** Larger clipboards keep the IDE's default paste, including its own size check. */
        const val LIMIT = 1 shl 20

        private val blockStart = Regex("^(=+ |[-*+.] |\\d+[.)] |> |\\| |:{1,2} |\\*\\*\\*|---)")

        /** Imported HTML that must stand apart from neighboring text, unlike an inline span. */
        fun isBlock(carve: String) = '\n' in carve || blockStart.containsMatchIn(carve)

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
            if ('\t' !in plain || plain.length > LIMIT) return null
            val rows = plain.removeSuffix("\n").split('\n').map { it.split('\t') }
            if (rows.first().size < 2 || rows.any { it.size != rows.first().size }) return null
            if (rows.all { row -> row.all { it.isBlank() } }) return null
            return Cells(plain, rows)
        }
    }
}
