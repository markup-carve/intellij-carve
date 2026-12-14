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

    /** Source headings are matched by explicit id or by their common slug spelling. */
    fun headingLine(source: String, fragment: String): Int? {
        val id = fragment.removePrefix("#")
        return source.lineSequence().indexOfFirst { line ->
            val heading = Regex("^\\s{0,3}(?:=+|#{1,6})\\s+(.+)").find(line) ?: return@indexOfFirst false
            val title = heading.groupValues[1]
            val explicit = Regex("\\{#([^}]+)}").find(title)?.groupValues?.get(1)
            val slug = title.replace(Regex("\\{#.*?}"), "").trim().lowercase()
                .replace(Regex("[^\\p{L}\\p{N} -]"), "").replace(Regex("\\s+"), "-")
            id == explicit || id == slug
        }.takeIf { it >= 0 }
    }
}
