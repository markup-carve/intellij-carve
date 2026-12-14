package org.markupcarve.carve.lsp

import com.intellij.openapi.project.Project

/** Implemented only when the optional LSP4IJ plugin is installed. */
interface CarveLspStatus {
    fun isRunning(project: Project): Boolean
}
