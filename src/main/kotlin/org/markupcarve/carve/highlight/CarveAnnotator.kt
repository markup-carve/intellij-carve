package org.markupcarve.carve.highlight

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.project.DumbAware
import com.intellij.psi.PsiElement
import org.markupcarve.carve.lang.CarvePsiFile

/**
 * Colours Carve's structural markers, layered on top of the TextMate base highlighting.
 *
 * Runs once per file (on the [CarvePsiFile] root), scans the text with [CarveMarkerScanner],
 * and emits a silent, informational annotation per marker carrying that marker's
 * [CarveColors] attribute key. Annotations paint above the syntax-highlighter layer, so these
 * override TextMate's single keyword colour for the markers. [CarveHighlightScanner] adds the
 * tokens that TextMate would leave in the plain text colour, and takes the colour off text that only looks like
 * markup on its own line. The rest stays as TextMate rendered it.
 */
class CarveAnnotator : Annotator, DumbAware {
    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        if (element !is CarvePsiFile) return
        val markers = CarveMarkerScanner.scan(element.text)
        val textMate = CarveHighlightScanner.scanWithMarkers(element.text, element.project, element.viewProvider.virtualFile, markers)
        val text = TextAttributes().apply { foregroundColor = EditorColorsManager.getInstance().globalScheme.defaultForeground }
        for (range in textMate.plain) {
            holder.newSilentAnnotation(HighlightSeverity.INFORMATION).range(range).enforcedTextAttributes(text).create()
        }
        for (span in markers + textMate.markers) {
            holder.newSilentAnnotation(HighlightSeverity.INFORMATION)
                .range(span.range)
                .textAttributes(span.key)
                .create()
        }
        for (range in textMate.highlights) {
            holder.newSilentAnnotation(HighlightSeverity.INFORMATION)
                .range(range)
                .textAttributes(CarveColors.HIGHLIGHT)
                .create()
        }
    }
}
