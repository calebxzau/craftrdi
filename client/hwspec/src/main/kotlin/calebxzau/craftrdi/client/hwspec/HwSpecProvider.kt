package calebxzau.craftrdi.client.hwspec

import calebxzau.craftrdi.shared.model.system.HwSpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

fun interface HwSpecSource {
    suspend fun get(): Result<HwSpec>
}

class HwSpecProvider internal constructor(
    private val collector: HwSpecCollector,
    private val dispatcher: CoroutineDispatcher
) : HwSpecSource {
    constructor() : this(OshiHwSpecCollector(), Dispatchers.IO)

    private val cacheLock = Mutex()

    @Volatile
    private var cached: HwSpec? = null

    override suspend fun get(): Result<HwSpec> {
        cached?.let { return Result.success(it) }
        return cacheLock.withLock {
            cached?.let { return@withLock Result.success(it) }
            withContext(dispatcher) {
                runCatching { collector.collect() }
            }.onSuccess { cached = it }
        }
    }
}

internal fun interface HwSpecCollector {
    fun collect(): HwSpec
}
