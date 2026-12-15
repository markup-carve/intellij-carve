package org.markupcarve.carve.wordcount

import org.markupcarve.carve.CarveConverter
import javax.swing.text.html.HTMLEditorKit
import javax.swing.text.html.HTML
import javax.swing.text.MutableAttributeSet
import javax.swing.text.html.parser.ParserDelegator
import java.io.StringReader

internal data class CarveTextCount(val words: Int, val characters: Int) {
    val readingMinutes: Int get() = if (words == 0) 0 else (words + 199) / 200
}

internal object CarveTextCounter {
    // Swing reports modern block elements as simple tags, including their closing tags.
    private val additionalBlocks = setOf(
        "address", "article", "aside", "details", "dialog", "figcaption", "figure", "footer",
        "header", "hgroup", "main", "nav", "section", "summary",
    )

    private fun HTML.Tag.separatesText(): Boolean =
        isBlock || breaksFlow() || this == HTML.Tag.CAPTION || toString() in additionalBlocks

    fun count(source: String): CarveTextCount = countHtml(CarveConverter.toHtml(source, allowRawHtml = false))

    fun countHtml(html: String): CarveTextCount {
        val text = StringBuilder()
        var hiddenDepth = 0
        val parser = object : HTMLEditorKit.ParserCallback() {
            override fun handleStartTag(tag: HTML.Tag, attributes: MutableAttributeSet, position: Int) {
                if (hiddenDepth > 0) {
                    hiddenDepth++
                    return
                }
                val classes = attributes.getAttribute(HTML.Attribute.CLASS)?.toString() ?: ""
                if (tag == HTML.Tag.SCRIPT || tag == HTML.Tag.STYLE || classes.split(' ').contains("permalink")) {
                    hiddenDepth = 1
                    return
                }
                if (tag.separatesText()) text.append(' ')
            }

            override fun handleSimpleTag(tag: HTML.Tag, attributes: MutableAttributeSet, position: Int) {
                if (hiddenDepth == 0 && tag.separatesText()) text.append(' ')
            }

            override fun handleEndTag(tag: HTML.Tag, position: Int) {
                if (hiddenDepth > 0) {
                    hiddenDepth--
                    return
                }
                if (tag.separatesText()) text.append(' ')
            }

            override fun handleText(data: CharArray, position: Int) {
                if (hiddenDepth == 0) text.append(data)
            }
        }
        ParserDelegator().parse(StringReader(html), parser, true)
        val rendered = text.toString().replace('\u00a0', ' ').trim().replace(Regex("\\s+"), " ")
        val words = Regex("\\S+").findAll(rendered).count()
        return CarveTextCount(words, rendered.codePointCount(0, rendered.length))
    }
}
