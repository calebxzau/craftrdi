package calebxzau.craftrdi.client.download

import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExpectedDigestTest {
    @Test
    fun verifiesSha1() {
        val file = Files.createTempFile("craftrdi-sha1", ".txt")
        try {
            file.writeText("abc")

            assertTrue(
                file.matches(
                    ExpectedDigest(
                        algorithm = DigestAlgorithm.SHA1,
                        value = "a9993e364706816aba3e25717850c26c9cd0d89d"
                    )
                )
            )
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun curseForgeFingerprintIgnoresWhitespace() {
        assertEquals(
            calculateCurseForgeFingerprint("abc".encodeToByteArray()),
            calculateCurseForgeFingerprint("a b\nc\r\t".encodeToByteArray())
        )
    }

    @Test
    fun calculatesCurseForgeFingerprintFromFileStream() {
        val file = Files.createTempFile("craftrdi-curseforge", ".txt")
        try {
            file.writeText("abc")

            assertEquals("1621425345", file.calculateDigest(DigestAlgorithm.CURSEFORGE_MURMUR2))
        } finally {
            Files.deleteIfExists(file)
        }
    }
}
