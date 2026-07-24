package calebxzau.craftrdi.client.play

import calebxzau.craftrdi.client.database.PlayEndReason
import calebxzau.craftrdi.client.database.PlayRecordStore
import calebxzau.craftrdi.client.game.GameInstallation
import calebxzau.craftrdi.client.game.GameLaunchRequest
import calebxzau.craftrdi.client.game.GameLauncher
import calebxzau.craftrdi.client.game.GameProcessEvent
import calebxzau.craftrdi.client.game.GameWindowSize
import calebxzau.craftrdi.client.game.GameBridgeRuntimeClasspath
import calebxzau.craftrdi.client.game.LaunchAccount
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.gamebridge.GameBridgeHost
import calebxzau.craftrdi.client.gamebridge.GameBridgeLease
import calebxzau.craftrdi.client.modpack.ModpackDeleter
import calebxzau.craftrdi.client.modpack.ModpackModFileService
import calebxzau.craftrdi.client.modpack.ModpackModManager
import calebxzau.craftrdi.client.task.ClientTaskManager
import calebxzau.craftrdi.client.task.Task
import calebxzau.craftrdi.client.task.TaskCancelledException
import calebxzau.craftrdi.client.task.TaskQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.joinAll
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

fun interface PlayIdentityProvider {
    fun currentIdentity(): PlayIdentity
}

class PlayCoordinator(
    private val minecraftDir: Path,
    private val identityProvider: PlayIdentityProvider,
    private val repairer: RuntimePreparer,
    private val launcher: GameLauncher,
    private val playRecordStore: PlayRecordStore,
    private val physicalMemoryProvider: PhysicalMemoryProvider,
    private val configuredMemoryMbProvider: () -> Int,
    private val modFileService: ModpackModFileService,
    private val windowSizeProvider: () -> GameWindowSize? = { null },
    private val taskQueue: TaskQueue = ClientTaskManager,
    private val gameBridgeHost: GameBridgeHost? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = System::currentTimeMillis
) : AutoCloseable {
    private val lock = Any()
    private val mutableSessions = MutableStateFlow<List<PlaySession>>(emptyList())

    val sessions: StateFlow<List<PlaySession>> = mutableSessions.asStateFlow()

    suspend fun recoverInterruptedPlayRecords() {
        playRecordStore.recoverInterrupted().getOrThrow()
    }

    fun launch(modpack: Modpack): PlayLaunchResult =
        synchronized(lock) {
            if (taskQueue.activeEntry(ModpackDeleter.deletionDedupeKey(modpack.id)) != null) {
                return PlayLaunchResult.Rejected("整合包正在删除")
            }
            if (taskQueue.activeEntry(ModpackModManager.dedupeKey(modpack.id)) != null) {
                return PlayLaunchResult.Rejected("整合包正在执行Mod操作")
            }
            sessions.value.firstOrNull {
                it.modpack.value.id == modpack.id && it.status.value.isActive
            }?.let { return PlayLaunchResult.Existing(it.id) }
            if (sessions.value.count { it.status.value.isActive } >= MAX_ACTIVE_SESSIONS) {
                return PlayLaunchResult.Rejected("最多只能同时运行${MAX_ACTIVE_SESSIONS}个整合包")
            }
            if (sessions.value.any {
                    it.status.value == PlaySessionStatus.PREPARING ||
                        it.status.value == PlaySessionStatus.CANCELLING
                }
            ) {
                return PlayLaunchResult.Rejected("另一个整合包正在准备启动")
            }

            val session = PlaySession(Uuid.generateV7().toJavaUuid(), modpack)
            mutableSessions.value = sessions.value + session
            val task = Task.Leaf("启动整合包：${modpack.name}") { context ->
                prepareAndLaunch(session, context)
            }
            val submission = taskQueue.submit(task, PREPARATION_DEDUPE_KEY)
            if (!submission.submitted) {
                mutableSessions.value = sessions.value.filterNot { it.id == session.id }
                return PlayLaunchResult.Rejected("另一个整合包正在准备启动")
            }
            session.taskRunId = submission.runId
            PlayLaunchResult.Started(session.id)
        }

    fun cancel(sessionId: UUID) {
        val session = sessions.value.firstOrNull { it.id == sessionId } ?: return
        if (session.status.value != PlaySessionStatus.PREPARING) return
        session.setStatus(PlaySessionStatus.CANCELLING)
        session.append("[RDI] 正在取消启动准备")
        session.taskRunId?.let { runId ->
            taskQueue.cancel(runId, "已取消启动准备")
            scope.launch {
                while (taskQueue.entry(runId)?.status?.isActive == true) delay(50)
                if (session.status.value == PlaySessionStatus.CANCELLING) {
                    session.setStatus(PlaySessionStatus.CANCELLED)
                }
            }
        }
    }

    fun stop(sessionId: UUID) {
        stop(sessionId, PlayEndReason.USER_STOPPED)
    }

    fun remove(sessionId: UUID) {
        synchronized(lock) {
            val session = sessions.value.firstOrNull { it.id == sessionId } ?: return
            if (session.status.value.isActive) return
            mutableSessions.value = sessions.value.filterNot { it.id == sessionId }
        }
    }

    fun activeSession(modpackId: UUID): PlaySession? =
        sessions.value.firstOrNull { it.modpack.value.id == modpackId && it.status.value.isActive }

    fun updateModpackMetadata(modpack: Modpack) {
        sessions.value
            .filter { it.modpack.value.id == modpack.id }
            .forEach { it.updateModpack(modpack) }
    }

    suspend fun shutdownAndJoin() {
        sessions.value.filter { it.status.value == PlaySessionStatus.PREPARING }
            .forEach { session -> cancel(session.id) }
        while (sessions.value.any {
                it.status.value == PlaySessionStatus.PREPARING ||
                    it.status.value == PlaySessionStatus.CANCELLING
            }
        ) {
            delay(50)
        }
        val running = sessions.value.filter {
            it.status.value == PlaySessionStatus.RUNNING || it.status.value == PlaySessionStatus.STOPPING
        }
        running.forEach { stop(it.id, PlayEndReason.LAUNCHER_EXIT) }
        running.mapNotNull { it.exitJob }.joinAll()
    }

    override fun close() {
        scope.cancel()
    }

    private suspend fun prepareAndLaunch(
        session: PlaySession,
        context: calebxzau.craftrdi.client.task.TaskContext
    ) {
        var bridgeLease: GameBridgeLease? = null
        try {
            val modpack = session.modpack.value
            session.append("[RDI] 准备启动${modpack.name}")
            val instanceDir = minecraftDir.resolve("versions").resolve(modpack.id.toString())
            require(Files.isDirectory(instanceDir)) { "整合包目录不存在：$instanceDir" }
            val prepared = repairer.prepare(
                modpack = modpack,
                context = context,
                log = session::append
            )
            context.ensureActive()
            val identity = identityProvider.currentIdentity()
            val loaderVersion = modpack.mcVer.loaderVersions.getValue(modpack.loader)
            bridgeLease = gameBridgeHost?.allow(modpack.id)
            val bridgeJvmArgs = gameBridgeHost?.let { host ->
                listOf(
                    "-Dcraftrdi.gamebridge.port=${host.port}",
                    "-Dcraftrdi.modpack.id=${modpack.id}",
                )
            }.orEmpty()
            val bridgeClasspath = if (gameBridgeHost == null) {
                emptyList()
            } else {
                val hasKotlinForForge = modFileService
                    .containsEnabledMod(modpack.id, "kotlinforforge")
                    .getOrThrow()
                session.append(
                    if (hasKotlinForForge) {
                        "[RDI] 检测到Kotlin for Forge，使用整合包提供的Kotlin运行库"
                    } else {
                        "[RDI] 未检测到Kotlin for Forge，注入CraftRDI Kotlin运行库"
                    }
                )
                GameBridgeRuntimeClasspath.resolve(includeKotlinRuntime = !hasKotlinForForge)
            }
            val request = GameLaunchRequest(
                mcVersion = modpack.mcVer,
                installation = GameInstallation(
                    minecraftDir = minecraftDir,
                    instanceDir = instanceDir,
                    javaExecutable = prepared.javaExecutable
                ),
                account = LaunchAccount(
                    username = identity.username,
                    uuid = identity.uuid,
                    accessToken = identity.accessToken.orEmpty(),
                    userType = identity.userType
                ),
                loaderVersion = loaderVersion,
                versionId = modpack.id.toString(),
                windowSize = windowSizeProvider(),
                maxMemoryMb = resolveGameMemoryMb(
                    configuredMb = configuredMemoryMbProvider(),
                    physicalMemory = physicalMemoryProvider.read(),
                ),
                extraJvmArgs = modpack.mcVer.plusJvmArgs + bridgeJvmArgs,
                additionalClasspath = bridgeClasspath,
            )
            val running = launcher.launch(request, scope).getOrThrow()
            val startedAt = now()
            val recordId = Uuid.generateV7().toJavaUuid()
            try {
                playRecordStore.start(recordId, modpack.id, startedAt).getOrThrow()
            } catch (error: Exception) {
                running.stop(force = true)
                throw error
            }
            session.gameBridgeLease = bridgeLease
            bridgeLease = null
            session.recordId = recordId
            session.runningGame = running
            session.setStatus(PlaySessionStatus.RUNNING)
            session.append("[RDI] Minecraft进程已启动")
            observeRunningSession(session)
        } catch (cancellation: CancellationException) {
            session.setStatus(PlaySessionStatus.CANCELLED)
            session.append("[RDI] 启动准备已取消")
            throw cancellation
        } catch (cancellation: TaskCancelledException) {
            session.setStatus(PlaySessionStatus.CANCELLED)
            session.append("[RDI] 启动准备已取消")
            throw cancellation
        } catch (error: Exception) {
            session.setStatus(PlaySessionStatus.FAILED)
            session.append("[RDI] 启动失败：${error.message ?: "未知错误"}")
            throw error
        } finally {
            bridgeLease?.close()
        }
    }

    private fun observeRunningSession(session: PlaySession) {
        val running = session.runningGame ?: return
        scope.launch {
            running.events.collect { event ->
                when (event) {
                    is GameProcessEvent.Output -> session.append(event.line)
                    is GameProcessEvent.Exited -> Unit
                }
            }
        }
        scope.launch {
            while (session.status.value == PlaySessionStatus.RUNNING) {
                delay(HEARTBEAT_INTERVAL_MS)
                val recordId = session.recordId ?: break
                val failure = playRecordStore.heartbeat(recordId, now()).exceptionOrNull()
                if (failure != null) {
                    session.append("[RDI] 游玩记录心跳写入失败：${failure.message ?: "未知错误"}")
                    break
                }
            }
        }
        session.exitJob = scope.launch {
            val exit = running.awaitExit()
            val reason = session.requestedEndReason ?: PlayEndReason.EXITED
            try {
                session.recordId?.let { recordId ->
                    playRecordStore.finish(recordId, now(), reason, exit.exitCode).getOrThrow()
                }
            } catch (error: Exception) {
                session.append("[RDI] 游玩记录结束时间写入失败：${error.message ?: "未知错误"}")
            } finally {
                session.gameBridgeLease?.close()
                session.gameBridgeLease = null
                session.setStatus(PlaySessionStatus.EXITED)
                session.append("[RDI] Minecraft已退出，代码${exit.exitCode}")
            }
        }
    }

    private fun stop(sessionId: UUID, reason: PlayEndReason) {
        val session = sessions.value.firstOrNull { it.id == sessionId } ?: return
        if (session.status.value != PlaySessionStatus.RUNNING &&
            session.status.value != PlaySessionStatus.STOPPING
        ) return
        session.requestedEndReason = reason
        session.setStatus(PlaySessionStatus.STOPPING)
        session.runningGame?.stop()
        scope.launch {
            delay(STOP_GRACE_MILLIS)
            if (session.status.value == PlaySessionStatus.STOPPING) {
                session.runningGame?.stop(force = true)
            }
        }
    }

    private companion object {
        const val MAX_ACTIVE_SESSIONS = 5
        const val PREPARATION_DEDUPE_KEY = "minecraft-play"
        const val HEARTBEAT_INTERVAL_MS = 10_000L
        const val STOP_GRACE_MILLIS = 10_000L
    }
}

fun currentJavaExecutable(): Path {
    ProcessHandle.current().info().command().orElse(null)?.let { return Path.of(it) }
    val executable = if (System.getProperty("os.name").contains("windows", true)) "java.exe" else "java"
    return Path.of(System.getProperty("java.home"), "bin", executable)
}
