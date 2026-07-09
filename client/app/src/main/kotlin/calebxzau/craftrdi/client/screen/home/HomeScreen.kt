package calebxzau.craftrdi.client.screen.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.app.LocalAppBackgroundPainter
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.util.baseRoundCornerShape
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Composable
fun HomeScreen() {
    val background = LocalAppBackgroundPainter.current

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        Image(
            painter = background,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Surface(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(1f / 3f)
                .fillMaxHeight(0.5f),
            shape = baseRoundCornerShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircleIconButton(
                        icon = "\uF1B3",
                        label = "管理整合包",
                        size = 44.dp,
                        onClick = {}
                    )
                    CircleIconButton(
                        icon = "\uF04B",
                        label = "游玩",
                        size = 44.dp,
                        onClick = {}
                    )
                }
            }
        }
    }
}
