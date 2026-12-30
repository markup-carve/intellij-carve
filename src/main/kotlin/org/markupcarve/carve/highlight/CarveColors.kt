package org.markupcarve.carve.highlight

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey

/**
 * Editor colours for Carve's structural markers.
 *
 * TextMate provides the base highlighting for Carve files, but it collapses every structural
 * marker (`#`, `-`, `+`, `:::`, `|`, `>`, fences) onto a single "keyword" colour - so they all
 * look identical. This layer re-colours those markers, one distinct, user-customizable
 * colour each, and the text TextMate leaves in the plain colour (names, labels, attributes,
 * code spans). Strings, comments and emphasis stay with TextMate so the file still looks familiar.
 *
 * Each default is a *semantic* [DefaultLanguageHighlighterColors] key rather than a hard-coded
 * colour, so the markers take their hue from whatever editor scheme is active (and a fence
 * marker deliberately defaults to the same colour family as code, an id to a field colour, and
 * so on - familiar by construction). Users override any of them in
 * Settings | Editor | Color Scheme | Carve.
 */
object CarveColors {
    private fun key(externalName: String, fallback: TextAttributesKey): TextAttributesKey =
        TextAttributesKey.createTextAttributesKey(externalName, fallback)

    /** `=` .. `======` and `#` .. `######` heading markers. */
    val HEADING_MARKER = key("CARVE_HEADING_MARKER", DefaultLanguageHighlighterColors.KEYWORD)

    /** `-` `*` bullet and `1.` `a)` ordered-list markers. */
    val LIST_MARKER = key("CARVE_LIST_MARKER", DefaultLanguageHighlighterColors.NUMBER)

    /** The character between task-marker brackets. `_` shares the open color. */
    val TASK_OPEN = key("CARVE_TASK_OPEN", DefaultLanguageHighlighterColors.IDENTIFIER)
    val TASK_PROGRESS = key("CARVE_TASK_PROGRESS", DefaultLanguageHighlighterColors.CLASS_NAME)
    val TASK_BLOCKED = key("CARVE_TASK_BLOCKED", DefaultLanguageHighlighterColors.KEYWORD)
    val TASK_DONE = key("CARVE_TASK_DONE", DefaultLanguageHighlighterColors.STRING)
    val TASK_DROPPED = key("CARVE_TASK_DROPPED", DefaultLanguageHighlighterColors.LINE_COMMENT)
    val TASK_DEFERRED = key("CARVE_TASK_DEFERRED", DefaultLanguageHighlighterColors.DOC_COMMENT_TAG)
    val TASK_UNCERTAIN = key("CARVE_TASK_UNCERTAIN", DefaultLanguageHighlighterColors.INSTANCE_FIELD)

    /** Leading `+` list/table continuation marker. */
    val CONTINUATION_MARKER = key("CARVE_CONTINUATION_MARKER", DefaultLanguageHighlighterColors.METADATA)

    /** `:::` div and admonition fences. */
    val DIV_MARKER = key("CARVE_DIV_MARKER", DefaultLanguageHighlighterColors.MARKUP_TAG)

    /** `|` cell separators and `---` delimiter-row runs. */
    val TABLE_PIPE = key("CARVE_TABLE_PIPE", DefaultLanguageHighlighterColors.PARENTHESES)

    /** `=` at the start of a header cell. */
    val TABLE_HEADER = key("CARVE_TABLE_HEADER", DefaultLanguageHighlighterColors.CLASS_NAME)

    /** `<`, `>`, `~`, `?` alignment markers and GFM delimiter-row colons. */
    val TABLE_ALIGNMENT = key("CARVE_TABLE_ALIGNMENT", DefaultLanguageHighlighterColors.NUMBER)

    /** `^` row spans and `<` column spans. */
    val TABLE_SPAN = key("CARVE_TABLE_SPAN", DefaultLanguageHighlighterColors.INSTANCE_FIELD)

    /** `>` blockquote markers. */
    val QUOTE_MARKER = key("CARVE_QUOTE_MARKER", DefaultLanguageHighlighterColors.DOC_COMMENT_TAG)

    /** ` ``` ` fenced-code delimiters. Defaults to the code/string colour family. */
    val FENCE_MARKER = key("CARVE_FENCE_MARKER", DefaultLanguageHighlighterColors.STRING)

    /** Highlight (`=...=` and `{=...=}`) content. */
    val HIGHLIGHT = key("CARVE_HIGHLIGHT", DefaultLanguageHighlighterColors.IDENTIFIER)

    /** Text of a heading. */
    val HEADING_TEXT = key("CARVE_HEADING_TEXT", DefaultLanguageHighlighterColors.IDENTIFIER)

    /** Destination of a link, an image, an autolink or a cross-reference. */
    val LINK_URL = key("CARVE_LINK_URL", DefaultLanguageHighlighterColors.IDENTIFIER)

    /** Content of `{_..._}`. */
    val UNDERLINE = key("CARVE_UNDERLINE", DefaultLanguageHighlighterColors.IDENTIFIER)

    /** Content of a code span or an inline literal. */
    val INLINE_CODE = key("CARVE_INLINE_CODE", DefaultLanguageHighlighterColors.STRING)

    /** Content of a math span or block. */
    val MATH = key("CARVE_MATH", DefaultLanguageHighlighterColors.NUMBER)

    /** Content of `{^...^}` and `{,...,}`. */
    val SCRIPT = key("CARVE_SCRIPT", DefaultLanguageHighlighterColors.CONSTANT)

    /** Text of a `::` term. */
    val DEFINITION_TERM = key("CARVE_DEFINITION_TERM", DefaultLanguageHighlighterColors.INSTANCE_FIELD)

    /** Braces, names and `=` of an attribute block. Its values keep the string color. */
    val ATTRIBUTE = key("CARVE_ATTRIBUTE", DefaultLanguageHighlighterColors.METADATA)

    /** The word after a block marker: a div name, a code language, a raw or front matter format. */
    val BLOCK_NAME = key("CARVE_BLOCK_NAME", DefaultLanguageHighlighterColors.INSTANCE_FIELD)

    /** Labels of reference links, footnotes, citations and abbreviations. */
    val REFERENCE = key("CARVE_REFERENCE", DefaultLanguageHighlighterColors.STATIC_FIELD)

    /** `@name` and `#tag`. */
    val MENTION = key("CARVE_MENTION", DefaultLanguageHighlighterColors.METADATA)

    /** Snippet definitions and uses, and include directives. */
    val SNIPPET = key("CARVE_SNIPPET", DefaultLanguageHighlighterColors.CONSTANT)

    /** The color of a task box by its [state] character. */
    fun task(state: Char) = when (state) {
        ' ', '_' -> TASK_OPEN
        '/' -> TASK_PROGRESS
        '!' -> TASK_BLOCKED
        'x', 'X' -> TASK_DONE
        '-' -> TASK_DROPPED
        '>' -> TASK_DEFERRED
        '?' -> TASK_UNCERTAIN
        else -> error("not a task state: $state")
    }
}
