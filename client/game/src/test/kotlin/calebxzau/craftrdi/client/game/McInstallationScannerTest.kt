package calebxzau.craftrdi.client.game

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class McInstallationScannerTest {
    @Test
    fun savesEachDiscoveredInstallationAndCompletesTheFullScan() = runTest {
        val candidate = Path.of("C:/Games/.minecraft")
        val store = FakeStore()
        val scanner = scanner(
            store = store,
            source = FakeSource(listOf(candidate)),
            validator = FakeValidator(mapOf(candidate to McInstallationValidation.Valid(candidate)))
        )

        scanner.scanOnStartup()

        assertEquals(listOf(candidate), store.savedPaths)
        assertEquals(NOW, store.lastFullScanAt().getOrThrow())
        assertEquals(McScanState.Completed(1), scanner.state.value)
    }

    @Test
    fun skipsTheFullScanWhenTheLastScanIsLessThan72HoursOld() = runTest {
        val source = FakeSource(emptyList())
        val store = FakeStore(lastScanAt = NOW - 1_000)
        val scanner = scanner(store = store, source = source)

        scanner.scanOnStartup()

        assertEquals(0, source.scanCount)
        assertEquals(McScanState.Completed(0), scanner.state.value)
    }

    @Test
    fun removesAnInvalidSavedInstallationBeforeCheckingTheScanInterval() = runTest {
        val path = Path.of("C:/Old/.minecraft")
        val store = FakeStore(
            installations = listOf(McInstallation(path, 100L, 100L)),
            lastScanAt = NOW - 1_000
        )
        val source = FakeSource(emptyList())
        val scanner = scanner(
            store = store,
            source = source,
            validator = FakeValidator(mapOf(path to McInstallationValidation.Invalid))
        )

        scanner.scanOnStartup()

        assertEquals(emptyList(), store.list().getOrThrow())
        assertEquals(0, source.scanCount)
    }

    @Test
    fun keepsFoundResultsButDoesNotUpdateTheTimeAfterAnIncompleteScan() = runTest {
        val drive = Path.of("D:/")
        val candidate = Path.of("C:/Games/.minecraft")
        val store = FakeStore()
        val scanner = scanner(
            store = store,
            source = FakeSource(listOf(candidate), failedRoots = setOf(drive)),
            validator = FakeValidator(mapOf(candidate to McInstallationValidation.Valid(candidate)))
        )

        scanner.scanOnStartup()

        assertEquals(listOf(candidate), store.savedPaths)
        assertEquals(null, store.lastFullScanAt().getOrThrow())
        assertIs<McScanState.Failed>(scanner.state.value)
    }

    @Test
    fun ignoresASecondRequestWhileTheScannerIsRunning() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val source = object : McDirectorySource {
            var scanCount = 0

            override suspend fun find(
                roots: List<Path>,
                parallelism: Int,
                onCandidate: suspend (Path) -> Unit
            ): McDirectoryScanResult {
                scanCount++
                entered.complete(Unit)
                release.await()
                return McDirectoryScanResult()
            }
        }
        val scanner = scanner(store = FakeStore(), source = source)

        val first = async { scanner.scanOnStartup() }
        entered.await()
        scanner.scanOnStartup()
        release.complete(Unit)
        first.await()

        assertEquals(1, source.scanCount)
    }

    private fun scanner(
        store: FakeStore,
        source: McDirectorySource = FakeSource(emptyList()),
        validator: McInstallationValidator = FakeValidator()
    ) = McInstallationScanner(
        store = store,
        driveProvider = object : McDriveProvider {
            override fun fixedDrives(): List<Path> = listOf(Path.of("C:/"), Path.of("D:/"))
        },
        directorySource = source,
        validator = validator,
        clock = McClock { NOW }
    )

    private class FakeSource(
        private val candidates: List<Path>,
        private val failedRoots: Set<Path> = emptySet()
    ) : McDirectorySource {
        var scanCount = 0

        override suspend fun find(
            roots: List<Path>,
            parallelism: Int,
            onCandidate: suspend (Path) -> Unit
        ): McDirectoryScanResult {
            scanCount++
            candidates.forEach { onCandidate(it) }
            return McDirectoryScanResult(failedRoots)
        }
    }

    private class FakeValidator(
        private val validations: Map<Path, McInstallationValidation> = emptyMap()
    ) : McInstallationValidator {
        override fun validate(path: Path, fixedDrives: List<Path>): McInstallationValidation =
            validations[path] ?: McInstallationValidation.Invalid
    }

    private class FakeStore(
        installations: List<McInstallation> = emptyList(),
        private var lastScanAt: Long? = null
    ) : McInstallationStore {
        private val records = installations.associateByTo(linkedMapOf(), McInstallation::path)
        private val observed = MutableStateFlow(records.values.toList())
        val savedPaths = mutableListOf<Path>()

        override fun observeAll(): Flow<List<McInstallation>> = observed

        override suspend fun list(): Result<List<McInstallation>> = Result.success(records.values.toList())

        override suspend fun save(installation: McInstallation): Result<Unit> {
            val existing = records[installation.path]
            records[installation.path] = installation.copy(
                firstDiscoveredAt = existing?.firstDiscoveredAt ?: installation.firstDiscoveredAt
            )
            savedPaths.add(installation.path)
            observed.value = records.values.toList()
            return Result.success(Unit)
        }

        override suspend fun delete(path: Path): Result<Unit> {
            records.remove(path)
            observed.value = records.values.toList()
            return Result.success(Unit)
        }

        override suspend fun lastFullScanAt(): Result<Long?> = Result.success(lastScanAt)

        override suspend fun setLastFullScanAt(scannedAt: Long): Result<Unit> {
            lastScanAt = scannedAt
            return Result.success(Unit)
        }
    }

    private companion object {
        const val NOW = 1_000_000_000L
    }
}
