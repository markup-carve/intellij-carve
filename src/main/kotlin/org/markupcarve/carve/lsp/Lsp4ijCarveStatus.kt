package org.markupcarve.carve.lsp

import com.intellij.openapi.project.Project
import com.redhat.devtools.lsp4ij.LanguageServerManager
import com.redhat.devtools.lsp4ij.ServerStatus

class Lsp4ijCarveStatus : CarveLspStatus {
    override fun isRunning(project: Project): Boolean =
        LanguageServerManager.getInstance(project).getServerStatus("carveLanguageServer") == ServerStatus.started
}
