package org.markupcarve.carve.highlight

import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase
import com.intellij.openapi.options.colors.AttributesDescriptor
import com.intellij.openapi.options.colors.ColorDescriptor
import com.intellij.openapi.options.colors.ColorSettingsPage
import com.intellij.psi.tree.IElementType
import org.markupcarve.carve.CarveIcons
import javax.swing.Icon

/**
 * Settings | Editor | Color Scheme | Carve.
 *
 * Lets users recolour each structural marker. The demo text is annotated by matching the
 * `<name>` tags below to [CarveColors] keys, so the preview updates live as colours change.
 */
class CarveColorSettingsPage : ColorSettingsPage {

    override fun getDisplayName(): String = "Carve"

    override fun getIcon(): Icon = CarveIcons.FILE

    override fun getAttributeDescriptors(): Array<AttributesDescriptor> = DESCRIPTORS

    override fun getColorDescriptors(): Array<ColorDescriptor> = ColorDescriptor.EMPTY_ARRAY

    // No custom lexer highlighting in this preview - all colour comes from the tagged demo text.
    override fun getHighlighter(): SyntaxHighlighter = EMPTY_HIGHLIGHTER

    override fun getDemoText(): String = DEMO

    override fun getAdditionalHighlightingTagToDescriptorMap(): Map<String, TextAttributesKey> = TAGS

    private companion object {
        val DESCRIPTORS = arrayOf(
            AttributesDescriptor("Heading marker (#)", CarveColors.HEADING_MARKER),
            AttributesDescriptor("List marker (-, *, 1.)", CarveColors.LIST_MARKER),
            AttributesDescriptor("Task open ([ ], [_])", CarveColors.TASK_OPEN),
            AttributesDescriptor("Task in progress ([/])", CarveColors.TASK_PROGRESS),
            AttributesDescriptor("Task blocked ([!])", CarveColors.TASK_BLOCKED),
            AttributesDescriptor("Task done ([x])", CarveColors.TASK_DONE),
            AttributesDescriptor("Task dropped ([-])", CarveColors.TASK_DROPPED),
            AttributesDescriptor("Task deferred ([>])", CarveColors.TASK_DEFERRED),
            AttributesDescriptor("Task uncertain ([?])", CarveColors.TASK_UNCERTAIN),
            AttributesDescriptor("Continuation marker (+)", CarveColors.CONTINUATION_MARKER),
            AttributesDescriptor("Div / admonition (:::)", CarveColors.DIV_MARKER),
            AttributesDescriptor("Table boundary (|, ---)", CarveColors.TABLE_PIPE),
            AttributesDescriptor("Table header (=)", CarveColors.TABLE_HEADER),
            AttributesDescriptor("Table alignment (<, >, ~, ?)", CarveColors.TABLE_ALIGNMENT),
            AttributesDescriptor("Table span (^, <)", CarveColors.TABLE_SPAN),
            AttributesDescriptor("Blockquote marker (>)", CarveColors.QUOTE_MARKER),
            AttributesDescriptor("Code fence (```)", CarveColors.FENCE_MARKER),
            AttributesDescriptor("Highlight (=...=)", CarveColors.HIGHLIGHT),
            AttributesDescriptor("Heading text", CarveColors.HEADING_TEXT),
            AttributesDescriptor("Link destination", CarveColors.LINK_URL),
            AttributesDescriptor("Underline ({_..._})", CarveColors.UNDERLINE),
            AttributesDescriptor("Inline code (`...`)", CarveColors.INLINE_CODE),
            AttributesDescriptor("Math (\$`...`)", CarveColors.MATH),
            AttributesDescriptor("Superscript and subscript ({^...^}, {,...,})", CarveColors.SCRIPT),
            AttributesDescriptor("Definition term (:: ...)", CarveColors.DEFINITION_TERM),
            AttributesDescriptor("Attribute ({#id .class key=})", CarveColors.ATTRIBUTE),
            AttributesDescriptor("Block name and code language", CarveColors.BLOCK_NAME),
            AttributesDescriptor("Reference, footnote and citation label", CarveColors.REFERENCE),
            AttributesDescriptor("Mention and tag (@name, #tag)", CarveColors.MENTION),
            AttributesDescriptor("Snippet and include ({{ ... }})", CarveColors.SNIPPET),
        )

        val TAGS = mapOf(
            "h" to CarveColors.HEADING_MARKER,
            "li" to CarveColors.LIST_MARKER,
            "taskOpen" to CarveColors.TASK_OPEN,
            "taskProgress" to CarveColors.TASK_PROGRESS,
            "taskBlocked" to CarveColors.TASK_BLOCKED,
            "taskDone" to CarveColors.TASK_DONE,
            "taskDropped" to CarveColors.TASK_DROPPED,
            "taskDeferred" to CarveColors.TASK_DEFERRED,
            "taskUncertain" to CarveColors.TASK_UNCERTAIN,
            "cont" to CarveColors.CONTINUATION_MARKER,
            "div" to CarveColors.DIV_MARKER,
            "pipe" to CarveColors.TABLE_PIPE,
            "tableHeader" to CarveColors.TABLE_HEADER,
            "tableAlignment" to CarveColors.TABLE_ALIGNMENT,
            "tableSpan" to CarveColors.TABLE_SPAN,
            "q" to CarveColors.QUOTE_MARKER,
            "fence" to CarveColors.FENCE_MARKER,
            "mark" to CarveColors.HIGHLIGHT,
            "headingText" to CarveColors.HEADING_TEXT,
            "url" to CarveColors.LINK_URL,
            "underline" to CarveColors.UNDERLINE,
            "code" to CarveColors.INLINE_CODE,
            "math" to CarveColors.MATH,
            "script" to CarveColors.SCRIPT,
            "term" to CarveColors.DEFINITION_TERM,
            "attr" to CarveColors.ATTRIBUTE,
            "blockName" to CarveColors.BLOCK_NAME,
            "ref" to CarveColors.REFERENCE,
            "mention" to CarveColors.MENTION,
            "snippet" to CarveColors.SNIPPET,
        )

        val DEMO = """
            <h>#</h> <headingText>Heading</headingText>

            <li>-</li> a bullet item
            <li>1.</li> an ordered item
            <li>-</li> [<taskOpen> </taskOpen>] open
            <li>-</li> [<taskOpen>_</taskOpen>] open alias
            <li>-</li> [<taskProgress>/</taskProgress>] in progress
            <li>-</li> [<taskBlocked>!</taskBlocked>] blocked
            <li>-</li> [<taskDone>x</taskDone>] done
            <li>-</li> [<taskDropped>-</taskDropped>] dropped
            <li>-</li> [<taskDeferred>></taskDeferred>] deferred
            <li>-</li> [<taskUncertain>?</taskUncertain>] uncertain
            <cont>+</cont> a continuation line

            <q>></q> a blockquote

            This <mark>{=highlight=}</mark> stays visible on light and dark themes.

            Run `<code>make</code>` for <mention>@ada</mention>, see [the guide][<ref>guide</ref>]<attr>{.wide}</attr>.
            An {_<underline>underlined</underline>_} word and [a link](<url>https://example.org</url>).
            Water is H{,<script>2</script>,}O, area is ${'$'}`<math>a^2</math>`, and <snippet>{{ ${'$'}version }}</snippet> is current.

            :: <term>Term</term>
            :  Its description.

            <div>:::</div> <blockName>note</blockName>
            Inside an admonition.
            <div>:::</div>

            <pipe>|</pipe><tableHeader>=</tableHeader>{<tableAlignment>~</tableAlignment>} Name <pipe>|</pipe><tableHeader>=</tableHeader> Role <pipe>|</pipe>
            <pipe>|</pipe> Ada  <pipe>|</pipe> Dev  <pipe>|</pipe>
            <pipe>|</pipe> Ada  <pipe>|</pipe><tableSpan>^</tableSpan> <pipe>|</pipe>

            <fence>```</fence> <blockName>js</blockName>
            const x = 1
            <fence>```</fence>
        """.trimIndent()

        val EMPTY_HIGHLIGHTER: SyntaxHighlighter = object : SyntaxHighlighterBase() {
            override fun getHighlightingLexer() = com.intellij.lexer.EmptyLexer()
            override fun getTokenHighlights(tokenType: IElementType?): Array<TextAttributesKey> =
                TextAttributesKey.EMPTY_ARRAY
        }
    }
}
