package me.jagajaga.persist.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import me.jagajaga.persist.data.OutgoingFile
import me.jagajaga.persist.data.OutgoingImage
import java.awt.Frame
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO

/**
 * Attachments on a desktop: picked with the system's file dialog, pasted
 * from the clipboard. Copied into the outbox's folder first, as the phone
 * does, so the send no longer depends on the original.
 */
object Attachments {
    const val MAX_UPLOAD_BYTES = 200L * 1024 * 1024

    /** The system's open dialog (Finder's, on a Mac); several files at once. */
    fun pick(title: String, imagesOnly: Boolean): List<File> {
        val dialog = java.awt.FileDialog(null as Frame?, title, java.awt.FileDialog.LOAD)
        dialog.isMultipleMode = true
        if (imagesOnly) dialog.setFilenameFilter { _, name -> Images.mimeOf(name).startsWith("image/") }
        dialog.isVisible = true
        return dialog.files?.toList().orEmpty()
    }

    fun copyFile(file: File, dir: File): Result<OutgoingFile> = runCatching {
        if (file.length() > MAX_UPLOAD_BYTES) error("${file.name} is over ${MAX_UPLOAD_BYTES / 1024 / 1024} MB")
        val id = UUID.randomUUID().toString()
        dir.mkdirs()
        val target = File(dir, "$id-${file.name.replace('/', '_')}")
        file.copyTo(target, overwrite = true)
        OutgoingFile(name = file.name, localPath = target.path, size = target.length(), uploadId = id)
    }

    fun image(bytes: ByteArray, name: String, type: String, dir: File): OutgoingImage? {
        val (data, mediaType) = Images.forUpload(bytes, type) ?: return null
        val id = UUID.randomUUID().toString()
        dir.mkdirs()
        val local = File(dir, "$id-${name.replace('/', '_')}")
        local.writeBytes(data)
        return OutgoingImage(name = name, mediaType = mediaType, localPath = local.path, uploadId = id)
    }

    fun imageFile(file: File, dir: File): OutgoingImage? = runCatching { image(file.readBytes(), file.name, Images.mimeOf(file.name), dir) }.getOrNull()

    /** Cmd+V (Ctrl+V elsewhere) with a picture on the clipboard, and no text: the picture is attached. */
    fun isPaste(event: KeyEvent): Boolean =
        event.type == KeyEventType.KeyDown && event.key == Key.V && (event.isMetaPressed || event.isCtrlPressed)

    /** The clipboard's picture as PNG, or null when it holds text or nothing. */
    fun clipboardImage(): ByteArray? = runCatching {
        val clip = java.awt.Toolkit.getDefaultToolkit().systemClipboard
        if (clip.isDataFlavorAvailable(DataFlavor.stringFlavor)) return null
        if (clip.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
            @Suppress("UNCHECKED_CAST")
            val files = clip.getData(DataFlavor.javaFileListFlavor) as List<File>
            return files.firstOrNull { Images.mimeOf(it.name).startsWith("image/") }?.readBytes()
        }
        if (!clip.isDataFlavorAvailable(DataFlavor.imageFlavor)) return null
        val image = clip.getData(DataFlavor.imageFlavor) as java.awt.Image
        val buffered = image as? BufferedImage ?: BufferedImage(image.getWidth(null), image.getHeight(null), BufferedImage.TYPE_INT_ARGB).also {
            val g = it.createGraphics()
            g.drawImage(image, 0, 0, null)
            g.dispose()
        }
        ByteArrayOutputStream().use { out -> ImageIO.write(buffered, "png", out); out.toByteArray() }
    }.getOrNull()
}
