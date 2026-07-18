package calebxzau.craftrdi.client.modpack

import java.security.SecureRandom
import java.util.UUID

internal object UuidV7 {
    private val random = SecureRandom()

    fun generate(now: Long = System.currentTimeMillis()): UUID {
        val randomA = random.nextInt(1 shl 12).toLong()
        val randomB = random.nextLong() and 0x3fff_ffff_ffff_ffffL
        val mostSignificantBits = ((now and 0xffff_ffff_ffffL) shl 16) or 0x7000L or randomA
        val leastSignificantBits = Long.MIN_VALUE or randomB
        return UUID(mostSignificantBits, leastSignificantBits)
    }
}
