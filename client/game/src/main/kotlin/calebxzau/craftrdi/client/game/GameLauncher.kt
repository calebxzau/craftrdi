package calebxzau.craftrdi.client.game

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import java.nio.charset.StandardCharsets
import java.nio.file.Files

class GameLauncher {
    fun createLaunchPlan(request: GameLaunchRequest): Result<GameLaunchPlan> =
        runCatchingLaunch {
            ManifestLaunchResolver(request).createPlan()
        }

    fun launch(
        request: GameLaunchRequest,
        scope: CoroutineScope
    ): Result<RunningGame> = runCatchingLaunch {
        val plan = createLaunchPlan(request).getOrThrow()
        Files.createDirectories(plan.workingDir)
        val process = ProcessBuilder(plan.command)
            .directory(plan.workingDir.toFile())
            .redirectErrorStream(true)
            .start()
        val events = Channel<GameProcessEvent>(Channel.UNLIMITED)
        val exit = scope.async(Dispatchers.IO) {
            try {
                process.inputStream.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        if (line.isNotBlank()) {
                            events.send(GameProcessEvent.Output(line))
                        }
                    }
                }
                val exitCode = process.waitFor()
                events.send(GameProcessEvent.Exited(exitCode))
                GameExit(exitCode)
            } finally {
                events.close()
            }
        }
        RunningGame(process, events.receiveAsFlow(), exit)
    }

    private inline fun <T> runCatchingLaunch(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: Exception) {
            Result.failure(e)
        }
}
