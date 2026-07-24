package calebxzau.craftrdi.client.database

import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import java.nio.file.Files
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

class PlayRecordStoreTest {
    @Test
    fun aggregatesDurationAndRecoversInterruptedRecords() = runTest {
        val databaseFile = Files.createTempDirectory("play-record-store").resolve("data.db")
        val modpackStore = createModpackStore(databaseFile)
        val playStore = createPlayRecordStore(databaseFile)
        val modpackId = Uuid.generateV7().toJavaUuid()
        modpackStore.save(
            Modpack(
                id = modpackId,
                name = "Pack",
                mcVer = McVersion.MC20,
                loader = ModLoader.forge
            )
        ).getOrThrow()
        val completed = Uuid.generateV7().toJavaUuid()
        val interrupted = Uuid.generateV7().toJavaUuid()
        playStore.start(completed, modpackId, 1_000).getOrThrow()
        playStore.finish(completed, 11_000, PlayEndReason.EXITED, 0).getOrThrow()
        playStore.start(interrupted, modpackId, 20_000).getOrThrow()
        playStore.heartbeat(interrupted, 27_000).getOrThrow()

        playStore.recoverInterrupted().getOrThrow()

        val records = playStore.list(modpackId).getOrThrow()
        assertEquals(PlayEndReason.INTERRUPTED, records.first { it.id == interrupted }.endReason)
        assertEquals(27_000, records.first { it.id == interrupted }.endedAt)
        val stats = playStore.observeStats().first().single()
        assertEquals(2, stats.playCount)
        assertEquals(17, stats.playDurationSeconds)

        modpackStore.delete(modpackId).getOrThrow()
        assertEquals(emptyList(), playStore.list(modpackId).getOrThrow())
        playStore.close()
        modpackStore.close()
    }
}
