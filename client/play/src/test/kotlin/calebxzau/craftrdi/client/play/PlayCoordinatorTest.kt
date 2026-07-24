package calebxzau.craftrdi.client.play

import calebxzau.craftrdi.client.database.ModpackPlayStats
import calebxzau.craftrdi.client.database.PlayEndReason
import calebxzau.craftrdi.client.database.PlayRecord
import calebxzau.craftrdi.client.database.PlayRecordStore
import calebxzau.craftrdi.client.game.GameLauncher
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.modpack.ModpackModFileService
import calebxzau.craftrdi.client.task.Task
import calebxzau.craftrdi.client.task.TaskEntry
import calebxzau.craftrdi.client.task.TaskQueue
import calebxzau.craftrdi.client.task.TaskSubmission
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import java.nio.file.Path
import java.util.UUID
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

class PlayCoordinatorTest {
    @Test
    fun refusesConcurrentPreparationAndReturnsExistingSamePackSession() {
        val taskQueue = HoldingTaskQueue()
        val coordinator = coordinator(taskQueue)
        val first = modpack("First")
        val second = modpack("Second")

        assertIs<PlayLaunchResult.Started>(coordinator.launch(first))
        assertIs<PlayLaunchResult.Existing>(coordinator.launch(first))
        assertIs<PlayLaunchResult.Rejected>(coordinator.launch(second))
    }

    @Test
    fun limitsActiveSessionsToFiveAndReleasesSlotAfterExit() {
        val taskQueue = HoldingTaskQueue()
        val coordinator = coordinator(taskQueue)
        val modpacks = (1..6).map { index -> modpack("Pack $index") }

        modpacks.take(5).forEach { modpack ->
            assertIs<PlayLaunchResult.Started>(coordinator.launch(modpack))
            coordinator.sessions.value.last().setStatus(PlaySessionStatus.RUNNING)
            taskQueue.release()
        }

        assertIs<PlayLaunchResult.Existing>(coordinator.launch(modpacks.first()))
        val rejected = assertIs<PlayLaunchResult.Rejected>(coordinator.launch(modpacks.last()))
        assertEquals("最多只能同时运行5个整合包", rejected.message)

        coordinator.sessions.value.first().setStatus(PlaySessionStatus.EXITED)
        assertIs<PlayLaunchResult.Started>(coordinator.launch(modpacks.last()))
    }

    @Test
    fun updatesMetadataForAnExistingSession() {
        val coordinator = coordinator(HoldingTaskQueue())
        val modpack = modpack("Old name")
        assertIs<PlayLaunchResult.Started>(coordinator.launch(modpack))

        coordinator.updateModpackMetadata(modpack.copy(name = "New name", comment = "Updated"))

        assertEquals("New name", coordinator.sessions.value.single().modpack.value.name)
        assertEquals("Updated", coordinator.sessions.value.single().modpack.value.comment)
    }

    private fun coordinator(taskQueue: TaskQueue) = PlayCoordinator(
        minecraftDir = Path.of("mc"),
        identityProvider = PlayIdentityProvider {
            PlayIdentity("craftrdi_player", OFFLINE_UUID, null, "legacy")
        },
        repairer = RuntimePreparer { _, _, _ -> error("not executed") },
        launcher = GameLauncher(),
        playRecordStore = FakePlayRecordStore(),
        physicalMemoryProvider = PhysicalMemoryProvider { PhysicalMemory(32768, 16384) },
        configuredMemoryMbProvider = { 0 },
        modFileService = ModpackModFileService(Path.of("mc/versions")),
        taskQueue = taskQueue,
        scope = TestScope()
    )

    private fun modpack(name: String) = Modpack(
        id = Uuid.generateV7().toJavaUuid(),
        name = name,
        mcVer = McVersion.MC20,
        loader = ModLoader.forge
    )

    private class HoldingTaskQueue : TaskQueue {
        private var active: Pair<String, Task>? = null

        override fun submit(task: Task, dedupeKey: String?): TaskSubmission {
            if (active != null) return TaskSubmission(active!!.first, false)
            val runId = Uuid.generateV7().toString()
            active = runId to task
            return TaskSubmission(runId, true)
        }

        override fun activeEntry(dedupeKey: String): TaskEntry? = null

        override fun entry(runId: String): TaskEntry? = null

        fun release() {
            active = null
        }
    }

    private class FakePlayRecordStore : PlayRecordStore {
        override fun observeStats(): Flow<List<ModpackPlayStats>> = flowOf(emptyList())
        override suspend fun list(modpackId: UUID): Result<List<PlayRecord>> = Result.success(emptyList())
        override suspend fun start(recordId: UUID, modpackId: UUID, startedAt: Long) = Result.success(Unit)
        override suspend fun heartbeat(recordId: UUID, at: Long) = Result.success(Unit)
        override suspend fun finish(recordId: UUID, endedAt: Long, reason: PlayEndReason, exitCode: Int?) =
            Result.success(Unit)
        override suspend fun recoverInterrupted() = Result.success(Unit)
    }

    private companion object {
        const val OFFLINE_UUID = "00000000-0000-0000-0000-000000000001"
    }
}
