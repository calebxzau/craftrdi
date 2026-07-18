package calebxzau.craftrdi.client.modpack

import kotlin.test.Test
import kotlin.test.assertEquals

class UuidV7Test {
    @Test
    fun encodesTimestampVersionAndVariant() {
        val timestamp = 1_720_000_000_123L

        val id = UuidV7.generate(timestamp)

        assertEquals(timestamp, id.mostSignificantBits ushr 16)
        assertEquals(7, id.version())
        assertEquals(2, id.variant())
    }
}
