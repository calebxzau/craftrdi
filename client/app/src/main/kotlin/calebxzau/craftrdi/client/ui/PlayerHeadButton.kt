package calebxzau.craftrdi.client.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.util.loadImageBitmap

private const val DefaultSkinPath = "assets/images/steve_skin.png"

@Composable
fun PlayerHeadButton(
    name: String,
    skinImage: ImageBitmap? = null,
    avatarSize: Dp = 24.dp,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    showName: Boolean = true,
    onClick: () -> Unit = {}
) {
    val row = @Composable {
        Row(
            modifier = Modifier
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerHeadImage(
                skinImage = skinImage,
                modifier = Modifier.size(avatarSize)
            )

            if (showName) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = name,
                    style = textStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (showName) {
        row()
    } else {
        SimpleTooltip(name) { row() }
    }
}

@Composable
private fun PlayerHeadImage(
    skinImage: ImageBitmap?,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        val defaultSkinImage = remember {
            runCatching { loadImageBitmap(DefaultSkinPath) }.getOrNull()
        }
        val image = skinImage ?: defaultSkinImage
        if (image == null) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawRect(color = Color(0xFFA0A0A0))
            }
            return@Box
        }

        Canvas(modifier = Modifier.matchParentSize()) {
            val width = size.width.toInt()
            val height = size.height.toInt()
            drawImage(
                image = image,
                srcOffset = IntOffset(8, 8),
                srcSize = IntSize(8, 8),
                dstSize = IntSize(width, height),
                filterQuality = FilterQuality.None
            )
            drawImage(
                image = image,
                srcOffset = IntOffset(40, 8),
                srcSize = IntSize(8, 8),
                dstSize = IntSize(width, height),
                filterQuality = FilterQuality.None
            )
        }
    }
}
