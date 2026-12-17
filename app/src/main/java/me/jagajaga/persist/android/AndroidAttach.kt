package me.jagajaga.persist.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.jagajaga.persist.data.OutgoingFile
import me.jagajaga.persist.data.OutgoingImage
import me.jagajaga.persist.platform.Attach
import java.io.ByteArrayOutputStream

/** The photo picker and the document picker, copying what was picked into [dir] off the main thread. */
@Composable
internal fun rememberAndroidAttach(dir: java.io.File, onImage: (OutgoingImage) -> Unit, onFile: (OutgoingFile) -> Unit, onError: (String) -> Unit): Attach {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Off the main thread: shrinking a 12 MP photo froze the app for seconds.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) { uris ->
        scope.launch {
            for (uri in uris) {
                withContext(Dispatchers.IO) { encodeImage(context, uri, dir) }?.let(onImage)
                    ?: run { onError("Couldn't read that image") }
            }
        }
    }
    // Any file at all; copied off the main thread, since it may be large.
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            for (uri in uris) {
                val copied = withContext(Dispatchers.IO) { copyForUpload(context, uri, dir) }
                copied.onSuccess(onFile).onFailure { onError(it.message ?: "Couldn't read that file") }
            }
        }
    }
    return remember(picker, filePicker) {
        object : Attach {
            override fun pickPhotos() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            override fun pickFiles() = filePicker.launch(arrayOf("*/*"))
        }
    }
}

/**
 * Images from the keyboard (Gboard's clipboard, stickers) and from a
 * paste: without a receiver the keyboard says the app can't take them.
 */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun Modifier.androidReceiveImages(dir: java.io.File, onImage: (OutgoingImage) -> Unit, onError: (String) -> Unit): Modifier {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return contentReceiver(
        ReceiveContentListener { content ->
            if (!content.hasMediaType(MediaType.Image)) return@ReceiveContentListener content
            content.consume { item ->
                val uri = item.uri ?: return@consume false
                scope.launch {
                    withContext(Dispatchers.IO) { encodeImage(context, uri, dir) }?.let(onImage)
                        ?: run { onError("Couldn't read that image") }
                }
                true
            }
        },
    )
}

/**
 * A picked file, copied into the app's own storage so the send does not
 * depend on the original staying where it is. Refused over the server's limit.
 */
private fun copyForUpload(context: android.content.Context, uri: Uri, dir: java.io.File): Result<OutgoingFile> = runCatching {
    val resolver = context.contentResolver
    var name = "file"
    var size = -1L
    resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            c.getString(0)?.let { name = it }
            if (!c.isNull(1)) size = c.getLong(1)
        }
    }
    if (size > MAX_UPLOAD_BYTES) error("$name is over ${MAX_UPLOAD_BYTES / 1024 / 1024} MB")
    val id = java.util.UUID.randomUUID().toString()
    val target = java.io.File(dir, "$id-${name.replace('/', '_')}")
    resolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
    if (target.length() > MAX_UPLOAD_BYTES) {
        target.delete()
        error("$name is over ${MAX_UPLOAD_BYTES / 1024 / 1024} MB")
    }
    OutgoingFile(name = name, localPath = target.path, size = target.length(), uploadId = id)
}

private const val MAX_UPLOAD_BYTES = 200L * 1024 * 1024

/**
 * A picked image as an attachment, shrunk if it is big.
 *
 * The daemon refuses images over 5 MB, and on a bad network a phone photo at
 * full size is a send that never finishes: anything over 1.5 MB is scaled to
 * 2000 px on its long side and re-encoded as JPEG.
 */
private fun encodeImage(context: android.content.Context, uri: Uri, dir: java.io.File): OutgoingImage? = runCatching {
    val resolver = context.contentResolver
    val raw = resolver.openInputStream(uri)!!.use { it.readBytes() }
    val type = resolver.getType(uri) ?: "image/jpeg"
    val name = runCatching {
        resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')?.take(40) ?: "image"
    val bytes: ByteArray
    val mediaType: String
    if (raw.size <= 1_500_000 && type in setOf("image/jpeg", "image/png", "image/webp", "image/gif")) {
        bytes = raw
        mediaType = type
    } else {
        val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return@runCatching null
        val scale = minOf(1f, 2000f / maxOf(bitmap.width, bitmap.height))
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        bytes = out.toByteArray()
        mediaType = "image/jpeg"
    }
    val uploadId = java.util.UUID.randomUUID().toString()
    val local = java.io.File(dir, "$uploadId-${name.replace('/', '_')}")
    local.writeBytes(bytes)
    OutgoingImage(name = name, mediaType = mediaType, localPath = local.path, uploadId = uploadId)
}.getOrNull()
