package calebxzau.craftrdi.client.play

import kotlin.test.Test
import kotlin.test.assertEquals

class GameMemoryTest {
    @Test
    fun autoMemoryStaysWithinAutomaticRange() {
        assertEquals(8192, resolveGameMemoryMb(0, PhysicalMemory(32768, 4096)))
        assertEquals(12288, resolveGameMemoryMb(0, PhysicalMemory(32768, 12288)))
        assertEquals(16383, resolveGameMemoryMb(0, PhysicalMemory(32768, 24576)))
        assertEquals(8192, resolveGameMemoryMb(0, null))
    }

    @Test
    fun customMemoryIsNotLimitedByAutomaticMaximum() {
        assertEquals(24576, resolveGameMemoryMb(24576, PhysicalMemory(32768, 12288)))
    }
}
