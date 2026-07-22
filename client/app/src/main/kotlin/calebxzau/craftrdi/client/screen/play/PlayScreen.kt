package calebxzau.craftrdi.client.screen.play

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.play.PlayCoordinator
import calebxzau.craftrdi.client.play.PlaySessionStatus
import calebxzau.craftrdi.client.ui.Console
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import calebxzau.craftrdi.client.ui.TitleRow
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import java.util.UUID

@Serializable
data class PlayRoute(
    val sessionId: String? = null
)

@Composable
fun PlayScreen(
    initialSessionId: String?,
    onBack: () -> Unit,
    coordinator: PlayCoordinator = koinInject()
) {
    val sessions by coordinator.sessions.collectAsState()
    var selectedId by remember(initialSessionId) {
        mutableStateOf(initialSessionId?.let { runCatching { UUID.fromString(it) }.getOrNull() })
    }

    LaunchedEffect(sessions, initialSessionId) {
        if (selectedId == null || sessions.none { it.id == selectedId }) {
            selectedId = initialSessionId
                ?.let { id -> sessions.firstOrNull { it.id.toString() == id }?.id }
                ?: sessions.lastOrNull()?.id
        }
    }

    val selected = sessions.firstOrNull { it.id == selectedId }
    Box(Modifier.fillMaxSize()) {
        ScreenContentSurface {
            TitleRow("MC控制台", onBack = onBack)
            if (sessions.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无MC会话")
                }
                return@ScreenContentSurface
            }

            Row(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.width(190.dp).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    sessions.forEach { session ->
                        val status by session.status.collectAsState()
                        OutlinedButton(
                            onClick = { selectedId = session.id },
                            modifier = Modifier.width(190.dp)
                        ) {
                            Column {
                                Text(session.modpack.name, maxLines = 1)
                                Text(
                                    status.displayName(),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }

                selected?.let { session ->
                    PlaySessionContent(
                        session = session,
                        onCancel = { coordinator.cancel(session.id) },
                        onStop = { coordinator.stop(session.id) },
                        onRemove = { coordinator.remove(session.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.PlaySessionContent(
    session: calebxzau.craftrdi.client.play.PlaySession,
    onCancel: () -> Unit,
    onStop: () -> Unit,
    onRemove: () -> Unit
) {
    val status by session.status.collectAsState()

    Column(
        modifier = Modifier.weight(1f).fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("${session.modpack.name} · ${status.displayName()}")
            when (status) {
                PlaySessionStatus.PREPARING -> Button(onClick = onCancel) { Text("取消准备") }
                PlaySessionStatus.CANCELLING -> Button(onClick = {}, enabled = false) { Text("正在取消") }
                PlaySessionStatus.RUNNING -> Button(onClick = onStop) { Text("结束MC") }
                PlaySessionStatus.STOPPING -> Button(onClick = {}, enabled = false) { Text("正在结束") }
                PlaySessionStatus.EXITED,
                PlaySessionStatus.FAILED,
                PlaySessionStatus.CANCELLED -> OutlinedButton(onClick = onRemove) { Text("移除会话") }
            }
        }
        Console(session.console, Modifier.weight(1f))
    }
}

private fun PlaySessionStatus.displayName(): String = when (this) {
    PlaySessionStatus.PREPARING -> "准备中"
    PlaySessionStatus.CANCELLING -> "正在取消"
    PlaySessionStatus.RUNNING -> "运行中"
    PlaySessionStatus.STOPPING -> "正在结束"
    PlaySessionStatus.EXITED -> "已退出"
    PlaySessionStatus.FAILED -> "启动失败"
    PlaySessionStatus.CANCELLED -> "已取消"
}
