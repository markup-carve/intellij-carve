package org.markupcarve.carve.paste

import java.awt.Image
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import javax.imageio.ImageIO
import javax.swing.ImageIcon

internal class ImageStore(parent: Path, folder: String) {
    private val relative = normalize(folder)
    private val directory: Path

    init {
        folderError(folder)?.let { throw IOException(it) }
        var current = parent.toRealPath()
        for (part in relative.split('/')) {
            current = current.resolve(part)
            try {
                Files.createDirectory(current)
            } catch (exists: FileAlreadyExistsException) {
                if (Files.isSymbolicLink(current) || !Files.isDirectory(current)) throw exists
            }
        }
        directory = current
    }

    fun copy(file: File): String {
        val stem = file.nameWithoutExtension.replace(Regex("[^a-zA-Z0-9_.-]"), "-").ifBlank { "image" }
        return store(stem, file.extension) { destination ->
            file.inputStream().use { input -> Files.copy(input, destination) }
        }
    }

    fun save(image: Image): String {
        val icon = ImageIcon(image)
        if (icon.iconWidth <= 0 || icon.iconHeight <= 0) throw IOException("Cannot decode clipboard image.")
        val buffer = BufferedImage(icon.iconWidth, icon.iconHeight, BufferedImage.TYPE_INT_ARGB)
        val graphics = buffer.createGraphics()
        graphics.composite = java.awt.AlphaComposite.Src
        try {
            icon.paintIcon(null, graphics, 0, 0)
        } finally {
            graphics.dispose()
        }
        val bytes = ByteArrayOutputStream()
        if (!ImageIO.write(buffer, "png", bytes)) throw IOException("Cannot encode PNG.")
        return store("image", "png") { Files.write(it, bytes.toByteArray(), CREATE_NEW) }
    }

    private fun store(stem: String, extension: String, write: (Path) -> Unit): String {
        var index = 0
        while (true) {
            val name = if (index == 0) "$stem.$extension" else "$stem-$index.$extension"
            try {
                write(directory.resolve(name))
                return "![]($relative/$name)"
            } catch (_: FileAlreadyExistsException) {
                index++
            }
        }
    }

    companion object {
        private val segment = Regex("[a-zA-Z0-9_.-]+")

        private fun normalize(folder: String) = folder.trim().trimEnd('/').ifEmpty { "images" }

        /** Shared with the settings page, so a folder the store would refuse cannot be saved. */
        fun folderError(folder: String): String? =
            if (normalize(folder).split('/').all { it.matches(segment) && it != "." && it != ".." }) null
            else "Use a relative folder of letters, digits, '_', '.' and '-' segments, without '..'."
    }
}
