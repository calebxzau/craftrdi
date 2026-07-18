package calebxzau.craftrdi.client.hwspec

import calebxzau.craftrdi.shared.model.system.HwSpec
import oshi.SystemInfo
import oshi.util.EdidUtil
import java.awt.GraphicsEnvironment

internal class OshiHwSpecCollector : HwSpecCollector {
    override fun collect(): HwSpec {
        val systemInfo = SystemInfo()
        val hardware = systemInfo.hardware
        val processor = hardware.processor

        return HwSpec(
            model = "${hardware.computerSystem.manufacturer} ${hardware.computerSystem.model}",
            os = systemInfo.operatingSystem.run { "$manufacturer $family $versionInfo" },
            cpu = HwSpec.Cpu(
                name = normalizeCpuName(processor.processorIdentifier.name),
                cores = processor.physicalProcessorCount,
                threads = processor.logicalProcessorCount,
                frequency = processor.processorIdentifier.vendorFreq
            ),
            gpus = hardware.graphicsCards.map { card ->
                HwSpec.Gpu(name = card.name, vram = card.vRam)
            },
            mems = hardware.memory.physicalMemory.map { memory ->
                HwSpec.Memory(
                    size = memory.capacity,
                    type = memory.memoryType,
                    speed = memory.clockSpeed
                )
            },
            disk = hardware.diskStores.map { disk ->
                HwSpec.Disk(name = disk.name, size = disk.size, model = disk.model)
            },
            display = hardware.displays.mapNotNull { display ->
                runCatching {
                    val edid = display.edid
                    HwSpec.Display(
                        name = displayName(edid),
                        height = EdidUtil.getVcm(edid),
                        width = EdidUtil.getHcm(edid)
                    )
                }.getOrNull()
            },
            videoMode = currentDisplayModes()
        )
    }
}

internal fun normalizeCpuName(name: String): String = name.replace(whitespace, " ").trim()

private fun displayName(edid: ByteArray): String =
    EdidUtil.getDescriptors(edid).firstNotNullOfOrNull { descriptor ->
        if (EdidUtil.getDescriptorType(descriptor) == DISPLAY_NAME_DESCRIPTOR) {
            EdidUtil.getDescriptorText(descriptor)
        } else {
            null
        }
    }.orEmpty()

private fun currentDisplayModes(): List<String> = runCatching {
    GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { device ->
        device.displayMode.run { "${width}x${height}@${refreshRate}" }
    }
}.getOrDefault(emptyList())

private val whitespace = Regex("\\s+")
private const val DISPLAY_NAME_DESCRIPTOR = 0xfc
