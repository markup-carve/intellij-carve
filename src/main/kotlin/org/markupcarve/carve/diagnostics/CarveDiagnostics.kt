package org.markupcarve.carve.diagnostics

import com.intellij.openapi.util.TextRange

data class CarveDiagnostic(val code: String, val severity: String, val message: String, val range: TextRange)

/** Carve reports byte offsets; IntelliJ documents use UTF-16 offsets. */
internal object CarveDiagnosticRanges {
    fun convert(source: String, start: Int, end: Int): TextRange {
        fun offset(byte: Int): Int {
            var bytes = 0
            var index = 0
            while (index < source.length && bytes < byte) {
                val codePoint = Character.codePointAt(source, index)
                bytes += when {
                    codePoint <= 0x7f -> 1
                    codePoint <= 0x7ff -> 2
                    codePoint <= 0xffff -> 3
                    else -> 4
                }
                index += Character.charCount(codePoint)
            }
            return index
        }
        val from = offset(start.coerceAtLeast(0))
        return TextRange(from, offset(end.coerceAtLeast(start)).coerceAtLeast(from))
    }
}
