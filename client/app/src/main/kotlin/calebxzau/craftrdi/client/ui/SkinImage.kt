package calebxzau.craftrdi.client.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

@Composable
fun rememberSkinImage(url: String): ImageBitmap? = rememberIconImage(url, DefaultSkinPath)
