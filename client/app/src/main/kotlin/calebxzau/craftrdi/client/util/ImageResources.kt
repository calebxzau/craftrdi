package calebxzau.craftrdi.client.util

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

fun loadImageBitmap(path: String): ImageBitmap = Thread.currentThread().contextClassLoader
    .getResourceAsStream(path)
    ?.use { Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap() }
    ?: error("Image resource not found: $path")
