package coil.compose

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 桌面版 AsyncImage：支持 ByteArray / File / Uri(file) / https 地址，Skia 解码。 */
object DeskImages {
    private val cache = object : LinkedHashMap<Any, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, ImageBitmap>?): Boolean = size > 64
    }

    fun decode(bytes: ByteArray): ImageBitmap? = try {
        org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
    } catch (_: Throwable) { null }

    suspend fun load(model: Any?): ImageBitmap? = withContext(Dispatchers.IO) {
        if (model == null) return@withContext null
        val key: Any = if (model is ByteArray) model.contentHashCode() to model.size else model.toString()
        synchronized(cache) { cache[key] }?.let { return@withContext it }
        val bytes: ByteArray? = try {
            when (model) {
                is ByteArray -> model
                is java.io.File -> model.readBytes()
                is android.net.Uri -> model.toFile()?.readBytes() ?: fetch(model.toString())
                is String -> if (model.startsWith("http://") || model.startsWith("https://")) fetch(model)
                    else if (model.startsWith("file:")) android.net.Uri.parse(model).toFile()?.readBytes()
                    else if (model.startsWith("data:")) java.util.Base64.getDecoder().decode(model.substringAfter(","))
                    else java.io.File(model).takeIf { it.exists() }?.readBytes()
                else -> null
            }
        } catch (_: Exception) { null }
        val img = bytes?.let(::decode)
        if (img != null) synchronized(cache) { cache[key] = img }
        img
    }

    private fun fetch(url: String): ByteArray? {
        val c = okhttp3.OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(20)).build()
        c.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r -> return if (r.isSuccessful) r.body?.bytes() else null }
    }
}

@Composable
fun AsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
) {
    var img by remember(model) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(model) { img = DeskImages.load(model) }
    val i = img
    if (i != null) Image(i, contentDescription, modifier, alignment = alignment, contentScale = contentScale)
    else Box(modifier)
}
