package calebxzau.craftrdi.client.play

import com.sun.management.OperatingSystemMXBean
import java.lang.management.ManagementFactory

const val AUTO_GAME_MEMORY_MIN_MB = 8192
const val AUTO_GAME_MEMORY_MAX_MB = 16383
const val CUSTOM_GAME_MEMORY_MIN_MB = 4096

data class PhysicalMemory(
    val totalMb: Long,
    val availableMb: Long,
)

fun interface PhysicalMemoryProvider {
    fun read(): PhysicalMemory?
}

class SystemPhysicalMemoryProvider : PhysicalMemoryProvider {
    override fun read(): PhysicalMemory? = runCatching {
        val memory = ManagementFactory.getOperatingSystemMXBean() as OperatingSystemMXBean
        PhysicalMemory(
            totalMb = memory.totalMemorySize / BYTES_PER_MEBIBYTE,
            availableMb = memory.freeMemorySize / BYTES_PER_MEBIBYTE,
        )
    }.getOrNull()
}

fun resolveGameMemoryMb(configuredMb: Int, physicalMemory: PhysicalMemory?): Int {
    if (configuredMb > 0) return configuredMb
    return physicalMemory?.availableMb
        ?.coerceIn(AUTO_GAME_MEMORY_MIN_MB.toLong(), AUTO_GAME_MEMORY_MAX_MB.toLong())
        ?.toInt()
        ?: AUTO_GAME_MEMORY_MIN_MB
}

private const val BYTES_PER_MEBIBYTE = 1024L * 1024L
