package org.markupcarve.carve.paste

import com.intellij.codeInsight.editorActions.TextBlockTransferable
import com.intellij.openapi.editor.CaretStateTransferableData
import com.intellij.openapi.util.TextRange
import org.markupcarve.carve.CarveConverter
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
        /** Set by [convert]: anything but a single attribute-free paragraph stands apart from neighboring text. */
        @Volatile
        var block = false
            private set

        @Volatile
        private var edges = emptyList<CarveConverter.EdgeSpan>()

        override fun convert(parent: Path, folder: String): String? {
            val carve = CarveConverter.pasteToCarve(html).getOrNull()
                ?.removeSuffix("\n")?.takeIf { it.isNotBlank() } ?: return null
            // The importer separates top-level blocks by a blank line; a definition alone may render nothing.
            block = "\n\n" in carve || !INLINE.matches(CarveConverter.toHtml(carve).trim())
            if (!block) edges = CarveConverter.edgeSpans(carve)
            return carve
        }

        /** The converted [carve] for [range] of [text]: bare delimiters next to a letter would be literal. */
        fun fit(carve: String, text: CharSequence, range: TextRange): String {
            val before = range.startOffset > 0 && joins(Character.codePointBefore(text, range.startOffset))
            val after = range.endOffset < text.length && joins(Character.codePointAt(text, range.endOffset))
            return edges.filter { before && it.start == 0 || after && it.end == carve.length }
                .sortedByDescending { it.start }
                .fold(carve) { result, span -> result.replaceRange(span.start, span.end, span.braced) }
        }

        private fun joins(codePoint: Int) = WORD.matches(Character.toString(codePoint))

        private companion object {
            val WORD = Regex("[\\p{L}\\p{M}\\p{N}\\p{Cf}]")
            val INLINE = Regex("<p>(?:(?!</?p[ >]).)*</p>", RegexOption.DOT_MATCHES_ALL)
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

        private val dotAll = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        private val HTML_PREFIX = Regex("""\s+|<!--.*?-->|<head>.*?</head>|</?(?:html|body|meta)\b[^>]*>""", dotAll)
        private val EDITOR_BLOCK = Regex(
            """<(?:div\b[^>]*\bstyle="[^"]*\bwhite-space:\s*pre\s*[;"]|pre\s+style="background-color:#)""", dotAll,
        )
        private val RICH_TAG = Regex("""<(?!/?(?:div|span|br|pre|body|html)\b|!--)[a-z]""", dotAll)

        /** Source code copied from VS Code or another JetBrains IDE: colored text, not a rich document. */
        private fun isEditorCopy(html: String): Boolean {
            // A loop, since a repeated group in a regex overflows the stack on long input.
            var start = 0
            while (true) start = HTML_PREFIX.matchAt(html, start)?.range?.last?.plus(1) ?: break
            return EDITOR_BLOCK.matchesAt(html, start) && RICH_TAG.find(html, start) == null &&
                html.substringAfter("</pre>", "").replace(HTML_PREFIX, "").isEmpty()
        }

        private val TABLE = Regex("""<table\b""", RegexOption.IGNORE_CASE)
        /** What Google Sheets and Excel write into their HTML. A spreadsheet that adds a picture needs no mark. */
        private val SPREADSHEET = Regex(
            """<google-sheets-html-origin\b|<html\b[^>]*\burn:schemas-microsoft-com:office:excel\b|<meta\b[^>]*\bExcel\.Sheet\b""",
            RegexOption.IGNORE_CASE,
        )
        private val BODY = Regex("""<body\b""", RegexOption.IGNORE_CASE)

        /** A comment, or an opening or closing tag of the element, whose slash is the group. */
        private val GOOGLE_SHEET = Regex("""(?is)<!--(?:.*?-->|.*)|<(/?)google-sheets-html-origin(?=[\s>])""")

        /** Whether the [document] around [fragment] is a sheet: Excel marks the head, Google an element of the body. */
        private fun marksSheet(document: String, fragment: String): Boolean {
            if (SPREADSHEET.containsMatchIn(document.split(BODY, 2).first())) return true
            var start = document.indexOf("<!--StartFragment")
            if (start < 0 && fragment.isNotEmpty()) start = document.indexOf(fragment)
            if (start < 0) return false
            return GOOGLE_SHEET.findAll(document.substring(0, start)).lastOrNull { it.groups[1] != null }?.groupValues?.get(1) == ""
        }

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
            val raw = if (data.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                (data.getTransferData(DataFlavor.stringFlavor) as? String).orEmpty()
            } else ""
            if (raw.length > LIMIT) return null
            val plain = raw.replace("\r\n", "\n").replace('\r', '\n')
            val hasImage = data.isDataFlavorSupported(DataFlavor.imageFlavor)
            val flavors = data.transferDataFlavors.filter { it.isMimeTypeEqual("text/html") }
            val fragment = flavors.firstOrNull { it.getParameter("document") == "fragment" } ?: flavors.firstOrNull()
            // A clipboard reader may be read only once, so cells and HTML share its text.
            val html by lazy(LazyThreadSafetyMode.NONE) { fragment?.let { readHtml(data, it) } }
            if ('\t' in plain) {
                // A fragment may leave out the mark around it.
                val sheet = hasImage || html?.let(SPREADSHEET::containsMatchIn) == true ||
                    flavors.firstOrNull { it != fragment && it.getParameter("document") == "all" }
                        ?.let { readHtml(data, it) }?.let { marksSheet(it, html.orEmpty()) } == true
                // Plain cells lose the links, the formatting and the alignment of a table from a web page.
                val webTable = !sheet && html?.let { it.length <= LIMIT && TABLE.containsMatchIn(it) } == true
                if (!webTable) cells(plain, sheet)?.let { return it }
            }
            if (hasImage) {
                val image = data.getTransferData(DataFlavor.imageFlavor) as? Image
                if (image != null) return Picture(image)
            }
            val rich = html ?: return null
            return if (rich.length > LIMIT || rich.isBlank() || isEditorCopy(rich)) null else Html(plain, rich)
        }

        /** The text of an HTML [flavor], cut behind [LIMIT] characters. */
        private fun readHtml(data: Transferable, flavor: DataFlavor): String? = try {
            flavor.getReaderForText(data).use { reader ->
                val buffer = CharArray(LIMIT + 1)
                var length = 0
                while (length <= LIMIT) {
                    val read = reader.read(buffer, length, buffer.size - length)
                    if (read < 0) break
                    length += read
                }
                String(buffer, 0, length)
            }
        } catch (_: IOException) {
            null
        } catch (_: UnsupportedFlavorException) {
            null
        }

        private fun cells(plain: String, sheet: Boolean): Cells? {
            val rows = plain.removeSuffix("\n").split('\n').map { it.split('\t') }
            if (rows.first().size < 2 || rows.any { it.size != rows.first().size }) return null
            if (rows.all { row -> row.all { it.isBlank() } }) return null
            // Text indented by tabs has an empty first column too.
            if (!sheet && rows.all { it.first().isBlank() }) return null
            return Cells(plain, rows)
        }
    }
}
