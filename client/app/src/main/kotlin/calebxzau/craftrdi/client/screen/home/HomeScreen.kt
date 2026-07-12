package calebxzau.craftrdi.client.screen.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import kotlinx.serialization.Serializable

@Serializable
data class HomeRoute(
    val warning: String? = null,
    val warningId: Long = 0
)

@Composable
fun HomeScreen(
    warning: String? = null,
    warningId: Long = 0
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingWarning by rememberSaveable(warningId) { mutableStateOf(warning) }

    LaunchedEffect(warningId) {
        val message = pendingWarning ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        pendingWarning = null
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        ScreenContentSurface(
            containerAlpha = 0.94f,
            shadowElevation = 0.dp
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

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
        )
    }
}
