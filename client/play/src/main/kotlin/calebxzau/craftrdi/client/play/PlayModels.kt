package calebxzau.craftrdi.client.play

import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.game.RunningGame
import calebxzau.craftrdi.client.gamebridge.GameBridgeLease
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import java.util.UUID

enum class PlaySessionStatus {
    PREPARING,
    CANCELLING,
    RUNNING,
    STOPPING,
    EXITED,
    FAILED,
    CANCELLED;

    val isActive: Boolean
        get() = this == PREPARING || this == CANCELLING || this == RUNNING || this == STOPPING
}

data class PlayIdentity(
    val username: String,
    val uuid: String,
    val accessToken: String?,
    val userType: String
)

class PlaySession internal constructor(
    val id: UUID,
    modpack: Modpack
) {
    private val mutableModpack = MutableStateFlow(modpack)
    private val mutableStatus = MutableStateFlow(PlaySessionStatus.PREPARING)
    val console = ConsoleState()

    val modpack: StateFlow<Modpack> = mutableModpack.asStateFlow()
    val status: StateFlow<PlaySessionStatus> = mutableStatus.asStateFlow()

    internal var taskRunId: String? = null
    internal var runningGame: RunningGame? = null
    internal var recordId: UUID? = null
    internal var exitJob: Job? = null
    internal var gameBridgeLease: GameBridgeLease? = null
    internal var requestedEndReason: calebxzau.craftrdi.client.database.PlayEndReason? = null

    internal fun setStatus(status: PlaySessionStatus) {
        mutableStatus.value = status
    }

    internal fun updateModpack(modpack: Modpack) {
        require(modpack.id == mutableModpack.value.id)
        mutableModpack.value = modpack
    }

    internal fun append(line: String) {
        if (line.isNotBlank()) console.append(line)
    }
}

sealed interface PlayLaunchResult {
    data class Started(val sessionId: UUID) : PlayLaunchResult
    data class Existing(val sessionId: UUID) : PlayLaunchResult
    data class Rejected(val message: String) : PlayLaunchResult
}
