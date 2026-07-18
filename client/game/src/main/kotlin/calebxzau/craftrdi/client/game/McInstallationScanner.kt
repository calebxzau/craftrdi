package calebxzau.craftrdi.client.game

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

sealed interface McScanState {
    data object Idle : McScanState
    data object ValidatingSaved : McScanState
    data class Scanning(val foundCount: Int) : McScanState
    data class Completed(val foundCount: Int) : McScanState
    data class Failed(val reason: String) : McScanState
}

class McInstallationScanner(
    private val store: McInstallationStore,
    private val driveProvider: McDriveProvider,
    private val directorySource: McDirectorySource,
    private val validator: McInstallationValidator,
    private val clock: McClock = McClock(System::currentTimeMillis)
) {
    private val scanMutex = Mutex()
    private val mutableState = MutableStateFlow<McScanState>(McScanState.Idle)

    val state: StateFlow<McScanState> = mutableState.asStateFlow()

    suspend fun scanOnStartup() {
        if (!scanMutex.tryLock()) return
        try {
            runScan()
        } finally {
            scanMutex.unlock()
        }
    }

    private suspend fun runScan() {
        logger.info { "start mc scan" }
        val fixedDrives = runCatching(driveProvider::fixedDrives).getOrElse {
            mutableState.value = McScanState.Failed(it.message ?: "Unable to enumerate fixed drives")
            return
        }
        if (fixedDrives.isEmpty()) {
            mutableState.value = McScanState.Failed("No local fixed drives found")
            return
        }
        val dispatcher = Dispatchers.IO.limitedParallelism(workerCount())

        mutableState.value = McScanState.ValidatingSaved
        val saved = store.list().getOrElse {
            mutableState.value = McScanState.Failed(it.message ?: "Unable to load saved MC installations")
            return
        }
        try {
            val validations = coroutineScope {
                saved.map { installation ->
                    async(dispatcher) {
                        installation to validator.validate(installation.path, fixedDrives)
                    }
                }.awaitAll()
            }
            for ((installation, validation) in validations) {
                when (validation) {
                    is McInstallationValidation.Valid -> {
                        store.save(
                            installation.copy(
                                path = validation.path,
                                lastSeenAt = clock.nowMillis()
                            )
                        ).getOrThrow()
                        if (validation.path != installation.path) {
                            store.delete(installation.path).getOrThrow()
                        }
                    }

                    McInstallationValidation.Invalid -> {
                        store.delete(installation.path).getOrThrow()
                    }

                    McInstallationValidation.Inaccessible -> Unit
                }
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            mutableState.value = McScanState.Failed(exception.message ?: "Unable to validate saved MC installations")
            return
        }

        val now = clock.nowMillis()
        val savedCount = store.list().getOrElse {
            mutableState.value = McScanState.Failed(it.message ?: "Unable to reload saved MC installations")
            return
        }.size
        val lastFullScanAt = store.lastFullScanAt().getOrElse {
            mutableState.value = McScanState.Failed(it.message ?: "Unable to load MC scan state")
            return
        }
        if (lastFullScanAt != null && now - lastFullScanAt < FULL_SCAN_INTERVAL_MS) {
            mutableState.value = McScanState.Completed(savedCount)
            return
        }

        mutableState.value = McScanState.Scanning(0)
        val foundPaths = ConcurrentHashMap.newKeySet<Path>()
        val foundCount = AtomicInteger()
        val writeFailed = AtomicBoolean()

        try {
            coroutineScope {
                val writes = Channel<Path>(Channel.UNLIMITED)
                val writer = launch(Dispatchers.IO) {
                    for (path in writes) {
                        store.save(
                            McInstallation(
                                path = path,
                                firstDiscoveredAt = now,
                                lastSeenAt = now
                            )
                        ).onSuccess {
                            logger.info { "Found MC game directory source: $path" }
                            val count = foundCount.incrementAndGet()
                            mutableState.value = McScanState.Scanning(count)
                        }.onFailure {
                            writeFailed.set(true)
                        }
                    }
                }

                val scanResult = withContext(dispatcher) {
                    directorySource.find(fixedDrives, workerCount()) { candidate ->
                        val validation = validator.validate(candidate, fixedDrives)
                        if (validation is McInstallationValidation.Valid && foundPaths.add(validation.path)) {
                            writes.send(validation.path)
                        }
                    }
                }
                writes.close()
                writer.join()

                if (!scanResult.completed || writeFailed.get()) {
                    val reason = if (writeFailed.get()) {
                        "Unable to save one or more MC installations"
                    } else {
                        "Unable to scan: ${scanResult.failedRoots.joinToString()}"
                    }
                    mutableState.value = McScanState.Failed(reason)
                    return@coroutineScope
                }

                store.setLastFullScanAt(clock.nowMillis()).getOrThrow()
                mutableState.value = McScanState.Completed(foundCount.get())
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            mutableState.value = McScanState.Failed(exception.message ?: "MC installation scan failed")
        }
    }

    private fun workerCount(): Int =
        (Runtime.getRuntime().availableProcessors() * 2).coerceIn(8, 32)

    private companion object {
        val logger = KotlinLogging.logger {}
        const val FULL_SCAN_INTERVAL_MS = 72L * 60 * 60 * 1000
    }
}
