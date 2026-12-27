package org.markupcarve.carve.includes

/**
 * What a flatten has to tell the user afterwards.
 *
 * Three effects ambush people otherwise, and all are stated rather than left to
 * be found in a published page: the output is canonical Carve, so formatting is
 * normalized rather than preserved, an include that did not expand is still a
 * directive, and a document whose files define the same footnote or reference
 * key cannot become one file.
 */
object CarveFlattenReport {

    private const val MAX_LISTED = 10

    /** Why the document cannot be written as one file, or null when it can (C2-T-048). */
    fun refusal(flattened: CarveIncludeExpansion.Flattened): String? =
        if (flattened.same) {
            null
        } else {
            "As one file this document would render differently, so nothing was written. Usually a " +
                "footnote, link reference or abbreviation is defined in more than one of the files; rename one of them." +
                if (flattened.unexpanded.isEmpty()) "" else "\n\nNot expanded:\n" + listed(flattened.unexpanded)
        }

    private fun listed(reasons: List<String>): String {
        val more = if (reasons.size > MAX_LISTED) listOf("... and ${reasons.size - MAX_LISTED} more") else emptyList()
        return (reasons.take(MAX_LISTED) + more).joinToString("\n")
    }

    fun summary(flattened: CarveIncludeExpansion.Flattened): String {
        val merged = flattened.merged.size
        val unexpanded = flattened.unexpanded
        val lines = mutableListOf(
            when {
                merged == 1 -> "Merged 1 included file. Formatting is normalized, not preserved."
                merged > 1 -> "Merged $merged included files. Formatting is normalized, not preserved."
                unexpanded.isEmpty() -> "No includes to merge; the output is this document as canonical Carve."
                else -> "No include was merged. Formatting is normalized, not preserved."
            },
        )
        if (unexpanded.isNotEmpty()) {
            lines += "The document is not self-contained. ${unexpanded.size} include(s) left as written:"
            lines += listed(unexpanded)
        }
        return lines.joinToString("\n")
    }
}
