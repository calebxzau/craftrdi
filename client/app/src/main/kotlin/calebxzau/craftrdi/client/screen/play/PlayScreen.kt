package calebxzau.craftrdi.client.screen.play

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import calebxzau.craftrdi.client.app.AppIcons
import calebxzau.craftrdi.client.play.PlayCoordinator
import calebxzau.craftrdi.client.play.PlaySession
import calebxzau.craftrdi.client.play.PlaySessionStatus
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.Console
import calebxzau.craftrdi.client.ui.ScreenContentSize
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import calebxzau.craftrdi.client.ui.TitleRow
import calebxzau.craftrdi.client.ui.displayName
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import java.util.UUID

@Serializable
data class PlayRoute(
    val sessionId: String
)

@Composable
fun PlayScreen(
    sessionId: String,
    onBack: () -> Unit,
    coordinator: PlayCoordinator = koinInject()
) {
    val sessions by coordinator.sessions.collectAsState()
    val parsedSessionId = remember(sessionId) {
        runCatching { UUID.fromString(sessionId) }.getOrNull()
    }
    val session = sessions.firstOrNull { it.id == parsedSessionId }

    LaunchedEffect(parsedSessionId, session) {
        if (session == null) {
            onBack()
        }
    }

    Box(Modifier.fillMaxSize()) {
        ScreenContentSurface(ScreenContentSize.LARGE) {
            TitleRow("MC控制台", onBack = onBack){
                session?.let {
                    PlaySessionContent(
                        session = it,
                        onCancel = { coordinator.cancel(it.id) },
                        onStop = { coordinator.stop(it.id) },
                        onRemove = { coordinator.remove(it.id) },
                    )
                }
            }
            session?.let { session ->
                Console(session.console, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PlaySessionContent(
    session: PlaySession,
    onCancel: () -> Unit,
    onStop: () -> Unit,
    onRemove: () -> Unit
) {
    val modpack by session.modpack.collectAsState()
    val status by session.status.collectAsState()
    val action = when (status) {
        PlaySessionStatus.PREPARING -> onCancel
        PlaySessionStatus.RUNNING -> onStop
        PlaySessionStatus.EXITED,
        PlaySessionStatus.FAILED,
        PlaySessionStatus.CANCELLED -> onRemove
        PlaySessionStatus.CANCELLING,
        PlaySessionStatus.STOPPING -> null
    }
    val actionLabel = when (status) {
        PlaySessionStatus.PREPARING -> "取消准备"
        PlaySessionStatus.CANCELLING -> "正在取消"
        PlaySessionStatus.RUNNING -> "结束MC"
        PlaySessionStatus.STOPPING -> "正在结束"
        PlaySessionStatus.EXITED,
        PlaySessionStatus.FAILED,
        PlaySessionStatus.CANCELLED -> "移除会话"
    }

    Text("${modpack.name} · ${status.displayName()}")
    CircleIconButton(
        icon = AppIcons.Stop,
        label = actionLabel,
        bgColor = MaterialTheme.colorScheme.error,
        enabled = action != null,
        showText = false,
        onClick = { action?.invoke() },
    )
}
