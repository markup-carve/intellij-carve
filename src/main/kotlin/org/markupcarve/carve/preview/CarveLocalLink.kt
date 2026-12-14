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

    /** Match explicit IDs and the renderer's default keep-case heading slugs. */
    fun headingLine(source: String, fragment: String): Int? {
        val suffixes = mutableMapOf<String, Int>()
        val taken = mutableSetOf<String>()
        source.lineSequence().forEachIndexed { index, line ->
            val heading = Regex("^\\s{0,3}(?:=+|#{1,6})\\s+(.+)").find(line) ?: return@forEachIndexed
            val title = heading.groupValues[1]
            val explicit = Regex("\\{#([^}]+)}").find(title)?.groupValues?.get(1)
            if (explicit != null) {
                taken += explicit
                if (fragment == explicit) return index
                return@forEachIndexed
            }
            val slug = title.replace(Regex("\\{#.*?}"), "").trim()
                .replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-')
                .let { if (it.firstOrNull()?.isDigit() == true) "s-$it" else it.ifEmpty { "s" } }
            var suffix = suffixes[slug] ?: 1
            var id = slug
            while (id in taken) id = "$slug-${++suffix}"
            suffixes[slug] = suffix
            taken += id
            if (fragment == id) return index
        }
        return null
    }
}
