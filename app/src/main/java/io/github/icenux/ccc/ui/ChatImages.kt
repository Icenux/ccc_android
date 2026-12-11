package io.github.icenux.ccc.ui

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.icenux.ccc.R
import io.github.icenux.ccc.ui.theme.CccColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Images in a conversation (#113): a picture sent from here goes to ccc with the message, which names it by a line
 * "[Image: /path]" (Claude Code reads the file); the chat shows such a line, and any picture of the transcript
 * (pasted in the terminal, a screenshot Claude read), as the picture.
 */
object ChatImages {
    /** At most this many in one message, as ccc takes them. */
    const val MAX = 4

    /** A picture goes at most this big on its longer side: enough to read a screenshot, small to send. */
    const val MAX_SIDE = 2000

    private val LINE = Regex("""^\[Image: (/.+)\]$""")

    /** The file names of the images [text] names, in order. */
    fun names(text: String): List<String> =
        text.lines().mapNotNull { LINE.matchEntire(it.trim())?.groupValues?.get(1)?.substringAfterLast('/') }

    /** [text] without its image lines: what the person wrote. */
    fun withoutImages(text: String): String = text.lines().filterNot { LINE.matches(it.trim()) }.joinToString("\n").trim()

    /** Where ccc gives an image sent in conversation [id]. */
    fun sentPath(id: Int, name: String) = "conversations/$id/images/$name"

    /** Where ccc gives the [n]-th picture of message [index] of conversation [id]. */
    fun messagePath(id: Int, index: Int, n: Int) = "conversations/$id/messages/$index/images/$n"

    /** The pictures already shown, by path: scrolling back and forth loads none twice. */
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    internal suspend fun bitmap(path: String, load: suspend (String) -> ByteArray?): ImageBitmap? {
        cache.get(path)?.let { return it }
        val bytes = runCatching { load(path) }.getOrNull() ?: return null
        val image = withContext(Dispatchers.Default) {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        } ?: return null
        cache.put(path, image)
        return image
    }

    /** A picked picture as ccc takes it: turned upright, at most [MAX_SIDE] on its longer side, JPEG, base64; null when it can't be read. */
    suspend fun encode(resolver: ContentResolver, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val side = max(info.size.width, info.size.height)
                if (side > MAX_SIDE) {
                    val scale = MAX_SIDE.toFloat() / side
                    decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val out = ByteArrayOutputStream()
            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }.getOrNull()
    }
}

/** Where the open conversation's pictures come from: its id and ccc (null: nowhere, e.g. a preview). */
class ImageSource(val conversation: Int, val load: suspend (String) -> ByteArray?)

val LocalImageSource = compositionLocalOf<ImageSource?> { null }

@Composable
fun ProvideImages(source: ImageSource?, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalImageSource provides source, content = content)

/** A row of a message's pictures, by their paths at ccc; a tap shows one big. */
@Composable
fun ChatImageRow(paths: List<String>, modifier: Modifier = Modifier) {
    if (paths.isEmpty()) return
    var open by remember { mutableStateOf<String?>(null) }
    Row(modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        paths.forEach { path -> RemoteImage(path, Modifier.size(120.dp).clickable { open = path }, ContentScale.Crop) }
    }
    open?.let { path ->
        Dialog(onDismissRequest = { open = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(CccColors.Background).clickable { open = null }, contentAlignment = Alignment.Center) {
                RemoteImage(path, Modifier.fillMaxWidth(), ContentScale.Fit)
            }
        }
    }
}

@Composable
private fun RemoteImage(path: String, modifier: Modifier, scale: ContentScale) {
    val source = LocalImageSource.current
    var image by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path, source) {
        if (source != null) {
            image = ChatImages.bitmap(path, source.load)
            failed = image == null
        }
    }
    val shape = RoundedCornerShape(5.dp)
    Box(modifier.clip(shape).border(1.dp, CccColors.Line, shape).background(CccColors.SurfaceHigh, shape), contentAlignment = Alignment.Center) {
        val shown = image
        when {
            shown != null -> Image(shown, stringResource(R.string.image), Modifier.fillMaxWidth(), contentScale = scale)
            failed || source == null -> Text(stringResource(R.string.image), color = CccColors.Faint)
            else -> CircularProgressIndicator(Modifier.size(20.dp), color = CccColors.Cyan, strokeWidth = 2.dp)
        }
    }
}

/** The pictures picked for the message being written, each with a way to drop it. */
@Composable
fun PickedImages(picked: List<Uri>, onRemove: (Uri) -> Unit) {
    if (picked.isEmpty()) return
    val context = androidx.compose.ui.platform.LocalContext.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        picked.forEach { uri ->
            var thumb by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(uri) {
                thumb = withContext(Dispatchers.IO) {
                    runCatching {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                            val side = max(info.size.width, info.size.height).coerceAtLeast(1)
                            val scale = (240f / side).coerceAtMost(1f)
                            decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
                        }.asImageBitmap()
                    }.getOrNull()
                }
            }
            val shape = RoundedCornerShape(5.dp)
            Box(Modifier.size(64.dp).clip(shape).border(1.dp, CccColors.LineBright, shape).clickable { onRemove(uri) }) {
                thumb?.let { Image(it, stringResource(R.string.image), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Text("✕", Modifier.align(Alignment.TopEnd).background(CccColors.Background.copy(alpha = 0.7f)).padding(horizontal = 4.dp),
                    color = CccColors.Text)
            }
        }
    }
}
