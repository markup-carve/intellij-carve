package org.markupcarve.carve.diagnostics

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.ExternalAnnotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.wm.StatusBar
import com.intellij.psi.PsiFile
import org.graalvm.polyglot.Context
import org.markupcarve.carve.CarveJsRuntime
import org.markupcarve.carve.lang.CarvePsiFile
import org.markupcarve.carve.lsp.CarveLspStatus
import org.markupcarve.carve.settings.CarveSettings

data class CollectedCarveText(val source: String, val upgrade: Boolean)

class CarveDiagnosticsAnnotator : ExternalAnnotator<CollectedCarveText, List<CarveDiagnostic>>(), DumbAware {
    override fun collectInformation(file: PsiFile, editor: Editor, hasErrors: Boolean): CollectedCarveText? {
        if (file !is CarvePsiFile) return null
        if (file.project.getService(CarveLspStatus::class.java)?.isRunning(file.project) == true) return null
        val source = file.text
        if (source.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            ApplicationManager.getApplication().invokeLater {
                StatusBar.Info.set("Carve diagnostics skipped: document exceeds 50 KB", file.project)
            }
            return null
        }
        return CollectedCarveText(source, CarveSettings.getInstance(file.project).lintUpgrade)
    }

    override fun doAnnotate(collectedInfo: CollectedCarveText?): List<CarveDiagnostic> {
        val source = collectedInfo?.source ?: return emptyList()
        return try {
            val runtime = ApplicationManager.getApplication()?.getService(CarveJsRuntime::class.java) ?: standaloneRuntime
            val bundle = runtime.bundleSource ?: return emptyList()
            Context.newBuilder("js").engine(runtime.engine).allowAllAccess(false).build().use { context ->
                context.eval(bundle)
                val lint = context.getBindings("js").getMember("carve")?.getMember("lint")
                    ?: return emptyList()
                val options = context.eval("js", "(upgrade) => ({ upgrade })").execute(collectedInfo.upgrade)
                val result = lint.execute(source, options)
                (0 until result.arraySize.toInt()).mapNotNull { index ->
                    val entry = result.getArrayElement(index.toLong())
                    val range = entry.getMember("range") ?: return@mapNotNull null
                    // This lint runs without a resolver, so the finding is about the plugin, not the document.
                    if (entry.getMember("code")?.asString() == "include-no-resolver") return@mapNotNull null
                    CarveDiagnostic(
                        entry.getMember("code")?.asString() ?: "carve",
                        entry.getMember("severity")?.asString() ?: "warning",
                        entry.getMember("message")?.asString() ?: "Carve diagnostic",
                        CarveDiagnosticRanges.convert(
                            source,
                            range.getMember("startOffset")?.asInt() ?: 0,
                            range.getMember("endOffset")?.asInt() ?: 0,
                        ),
                    )
                }
            }
        } catch (e: Exception) {
            LOG.warn("Carve fallback lint failed", e)
            emptyList()
        }
    }

    override fun apply(file: PsiFile, annotationResult: List<CarveDiagnostic>?, holder: AnnotationHolder) {
        if (file.project.getService(CarveLspStatus::class.java)?.isRunning(file.project) == true) return
        for (diagnostic in annotationResult.orEmpty()) {
            val severity = when (diagnostic.severity) {
                "error" -> HighlightSeverity.ERROR
                "info", "hint" -> HighlightSeverity.INFORMATION
                else -> HighlightSeverity.WARNING
            }
            holder.newAnnotation(severity, diagnostic.message)
                .range(diagnostic.range)
                .tooltip("${diagnostic.code}: ${diagnostic.message}")
                .create()
        }
    }

    companion object {
        const val MAX_BYTES = 50 * 1024
        private val standaloneRuntime by lazy { CarveJsRuntime() }
        private val LOG = Logger.getInstance(CarveDiagnosticsAnnotator::class.java)
    }
}
