package calebxzau.craftrdi.client.screen.modpackinfo

import calebxzau.craftrdi.client.database.ModpackPlayStats
import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.database.PlayEndReason
import calebxzau.craftrdi.client.database.PlayRecord
import calebxzau.craftrdi.client.database.PlayRecordStore
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ModpackInfoViewModelTest {
    @Test
    fun validatesAndSavesNormalizedMetadata() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val modpack = modpack(MODPACK_ID, "RDI")
        val store = FakeModpackStore(
            listOf(modpack, modpack(OTHER_ID, "Other"))
        )
        var synchronized: Modpack? = null
        var validatedIconUrl: String? = null
        try {
            val viewModel = ModpackInfoViewModel(
                modpackId = MODPACK_ID,
                modpackStore = store,
                playRecordStore = FakePlayRecordStore(),
                updatePlaySessionMetadata = { synchronized = it },
                validateIconUrl = { validatedIconUrl = it },
                ioDispatcher = dispatcher,
            )
            advanceUntilIdle()

            viewModel.updateName(" other ")
            assertEquals("整合包名称已存在", viewModel.state.value.nameError)
            assertFalse(viewModel.state.value.canSave)

            viewModel.updateName(" RDI Updated ")
            viewModel.updateComment(" Friends pack ")
            viewModel.updateIconUrl(" https://example.com/icon.png ")
            assertTrue(viewModel.state.value.canSave)
            viewModel.save()
            advanceUntilIdle()

            assertEquals("RDI Updated", store.saved?.name)
            assertEquals("Friends pack", store.saved?.comment)
            assertEquals("https://example.com/icon.png", store.saved?.iconUrl)
            assertEquals("https://example.com/icon.png", validatedIconUrl)
            assertEquals(store.saved, synchronized)
            assertFalse(viewModel.state.value.isDirty)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun observesPlayStats() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val stats = MutableStateFlow(
            listOf(ModpackPlayStats(MODPACK_ID, playCount = 3, playDurationSeconds = 3660))
        )
        try {
            val viewModel = ModpackInfoViewModel(
                modpackId = MODPACK_ID,
                modpackStore = FakeModpackStore(listOf(modpack(MODPACK_ID, "RDI"))),
                playRecordStore = FakePlayRecordStore(stats),
                updatePlaySessionMetadata = {},
                validateIconUrl = {},
                ioDispatcher = dispatcher,
            )
            advanceUntilIdle()

            assertEquals(3, viewModel.state.value.playCount)
            assertEquals(3660, viewModel.state.value.playDurationSeconds)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class FakeModpackStore(initial: List<Modpack>) : ModpackStore {
        private val modpacks = MutableStateFlow(initial)
        var saved: Modpack? = null

        override fun observeAll() = modpacks
        override suspend fun list() = Result.success(modpacks.value)
        override suspend fun find(id: UUID) = Result.success(modpacks.value.firstOrNull { it.id == id })
        override suspend fun findByName(name: String) = Result.success(
            modpacks.value.firstOrNull { it.name.equals(name, ignoreCase = true) }
        )

        override suspend fun save(modpack: Modpack): Result<Unit> {
            saved = modpack
            modpacks.value = modpacks.value.map { if (it.id == modpack.id) modpack else it }
            return Result.success(Unit)
        }

        override suspend fun delete(id: UUID) = Result.success(Unit)
    }

    private class FakePlayRecordStore(
        private val stats: MutableStateFlow<List<ModpackPlayStats>> = MutableStateFlow(emptyList())
    ) : PlayRecordStore {
        override fun observeStats() = stats
        override suspend fun list(modpackId: UUID) = Result.success(emptyList<PlayRecord>())
        override suspend fun start(recordId: UUID, modpackId: UUID, startedAt: Long) = Result.success(Unit)
        override suspend fun heartbeat(recordId: UUID, at: Long) = Result.success(Unit)
        override suspend fun finish(
            recordId: UUID,
            endedAt: Long,
            reason: PlayEndReason,
            exitCode: Int?,
        ) = Result.success(Unit)

        override suspend fun recoverInterrupted() = Result.success(Unit)
    }

    private companion object {
        val MODPACK_ID: UUID = UUID.fromString("0190f3a0-7b2c-7000-8000-000000000031")
        val OTHER_ID: UUID = UUID.fromString("0190f3a0-7b2c-7000-8000-000000000032")

        fun modpack(id: UUID, name: String) = Modpack(
            id = id,
            name = name,
            mcVer = McVersion.MC20,
            loader = ModLoader.forge,
        )
    }
}
