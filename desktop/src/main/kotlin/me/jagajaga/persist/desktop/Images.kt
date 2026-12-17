package me.jagajaga.persist.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode

/** Pictures through Skia, which Compose on the desktop draws with anyway. */
object Images {
    /** Decoded, then halved until neither side is over [maxSide]: what the phone's inSampleSize does. */
    fun decode(bytes: ByteArray, maxSide: Int = Int.MAX_VALUE): ImageBitmap? = runCatching {
        val image = Image.makeFromEncoded(bytes)
        val sample = sampleFor(image.width, image.height, maxSide)
        if (sample == 1) image.toComposeImageBitmap() else scaled(image, image.width / sample, image.height / sample).asComposeImageBitmap()
    }.getOrNull()

    /** Every [sample]th pixel each way. */
    fun decodeSampled(bytes: ByteArray, sample: Int): ImageBitmap? = runCatching {
        val image = Image.makeFromEncoded(bytes)
        if (sample <= 1) image.toComposeImageBitmap() else scaled(image, maxOf(1, image.width / sample), maxOf(1, image.height / sample)).asComposeImageBitmap()
    }.getOrNull()

    /** The power of two to divide by so neither side is over [maxSide]. */
    fun sampleFor(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        while (width / sample > maxSide || height / sample > maxSide) sample *= 2
        return sample
    }

    /**
     * A picture to attach: as it is when small and of a kind Claude reads,
     * else no more than 2000 px on its long side, as JPEG -- what the phone
     * does, for the same reasons (the daemon's 5 MB limit, slow links).
     */
    fun forUpload(bytes: ByteArray, type: String): Pair<ByteArray, String>? {
        if (bytes.size <= 1_500_000 && type in setOf("image/jpeg", "image/png", "image/webp", "image/gif")) return bytes to type
        val image = runCatching { Image.makeFromEncoded(bytes) }.getOrNull() ?: return null
        val scale = minOf(1f, 2000f / maxOf(image.width, image.height))
        val out = if (scale < 1f) Image.makeFromBitmap(scaled(image, (image.width * scale).toInt(), (image.height * scale).toInt())) else image
        val jpeg = out.encodeToData(EncodedImageFormat.JPEG, 85)?.bytes ?: return null
        return jpeg to "image/jpeg"
    }

    private fun scaled(image: Image, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap()
        bitmap.allocN32Pixels(width, height)
        image.scalePixels(bitmap.peekPixels()!!, FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), false)
        bitmap.setImmutable()
        return bitmap
    }

    fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "heic" -> "image/heic"
        "bmp" -> "image/bmp"
        else -> "application/octet-stream"
    }
}
