package calebxzau.craftrdi.client.hwspec

import calebxzau.craftrdi.shared.model.system.HwSpec
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HwSpecProviderTest {
    @Test
    fun cachesSuccessfulCollection() = runTest {
        var collectionCount = 0
        val spec = spec()
        val provider = HwSpecProvider(
            collector = HwSpecCollector {
                collectionCount++
                spec
            },
            dispatcher = StandardTestDispatcher(testScheduler)
        )

        val first = provider.get().getOrThrow()
        val second = provider.get().getOrThrow()

        assertSame(spec, first)
        assertSame(spec, second)
        assertEquals(1, collectionCount)
    }

    @Test
    fun retriesAfterCollectionFailure() = runTest {
        var collectionCount = 0
        val provider = HwSpecProvider(
            collector = HwSpecCollector {
                collectionCount++
                if (collectionCount == 1) error("probe failed")
                spec()
            },
            dispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(provider.get().isFailure)
        assertTrue(provider.get().isSuccess)
        assertEquals(2, collectionCount)
    }

    @Test
    fun keepsRdi5CompatibleSerializedFieldNames() {
        val json = Json.encodeToString(HwSpec.serializer(), spec())

        assertTrue(json.contains("\"gpus\""))
        assertTrue(json.contains("\"mems\""))
        assertTrue(json.contains("\"disk\""))
        assertTrue(json.contains("\"display\""))
        assertTrue(json.contains("\"videoMode\""))
    }

    @Test
    fun normalizesCpuWhitespace() {
        assertEquals("AMD Ryzen 9 9950X", normalizeCpuName(" AMD  Ryzen 9   9950X "))
    }

    private fun spec() = HwSpec(
        model = "Manufacturer Model",
        os = "Microsoft Windows 11",
        cpu = HwSpec.Cpu(
            name = "CPU",
            cores = 8,
            threads = 16,
            frequency = 4_000_000_000
        ),
        gpus = listOf(HwSpec.Gpu(name = "GPU", vram = 8_000_000_000)),
        mems = listOf(
            HwSpec.Memory(
                size = 16_000_000_000,
                type = "DDR5",
                speed = 6_000_000_000
            )
        ),
        disk = listOf(
            HwSpec.Disk(
                name = "Disk 0",
                size = 1_000_000_000_000,
                model = "SSD"
            )
        ),
        display = listOf(HwSpec.Display(name = "Monitor", height = 34, width = 60)),
        videoMode = listOf("2560x1440@144")
    )
}
