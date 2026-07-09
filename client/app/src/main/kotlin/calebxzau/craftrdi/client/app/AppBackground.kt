package calebxzau.craftrdi.client.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import calebxzau.craftrdi.client.util.loadImageBitmap

val LocalAppBackgroundPainter = staticCompositionLocalOf<Painter> {
    error("LocalAppBackgroundPainter is not provided")
}

@Composable
fun AppBackgroundProvider(content: @Composable () -> Unit) {
    val background = remember {
        BitmapPainter(loadImageBitmap("assets/images/bg.jpg"))
    }

    CompositionLocalProvider(
        LocalAppBackgroundPainter provides background,
        content = content
    )
}
