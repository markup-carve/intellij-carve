package org.markupcarve.carve.preview

import java.net.URI
import java.nio.file.Files
import java.nio.file.Path

/** Resolves preview links without allowing JCEF to load the target. */
object CarveLocalLink {
    data class Target(val path: Path, val fragment: String?)

    fun resolve(url: String, document: Path, root: Path): Target? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme != null && !uri.scheme.equals("file", ignoreCase = true)) return null
        if (uri.rawAuthority != null || uri.rawQuery != null || uri.isOpaque) return null
        val path = runCatching {
            if (uri.scheme != null) Path.of(URI(uri.scheme, uri.authority, uri.path, null, null)) else {
                val relative = URI(null, null, uri.path, null).path
                document.parent.resolve(relative)
            }
        }.getOrNull() ?: return null
        val canonicalRoot = runCatching { root.toRealPath() }.getOrNull() ?: return null
        val canonical = runCatching { path.toRealPath() }.getOrNull() ?: return null
        if (!canonical.startsWith(canonicalRoot) || !Files.isRegularFile(canonical)) return null
        val fragment = uri.fragment?.takeIf { it.isNotEmpty() }
        return Target(canonical, fragment)
    }

    /** The renderer supplies the actual id and one-based source line for each heading. */
    fun headingLine(renderedHtml: String, fragment: String): Int? {
        val headings = Regex("(?s)(?:<section\\b[^>]*>\\s*)?<h[1-6]\\b[^>]*>")
        val idAttribute = Regex("""\bid="([^"]+)"""")
        val lineAttribute = Regex("""\bdata-source-line="(\d+)"""")
        for (match in headings.findAll(renderedHtml)) {
            val markup = match.value
            val id = idAttribute.find(markup)?.groupValues?.get(1) ?: continue
            val line = lineAttribute.find(markup)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (id == fragment) return line - 1
        }
        return null
    }
}
