package calebxzau.craftrdi.client.download

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

enum class DigestAlgorithm {
    SHA1,
    CURSEFORGE_MURMUR2
}

data class ExpectedDigest(
    val algorithm: DigestAlgorithm,
    val value: String
) {
    init {
        require(value.isNotBlank()) { "Digest value cannot be blank" }
    }
}

fun Path.matches(
    expected: ExpectedDigest,
    checkCancelled: () -> Unit = {}
): Boolean = calculateDigest(expected.algorithm, checkCancelled).equals(expected.value, ignoreCase = true)

fun Path.calculateDigest(
    algorithm: DigestAlgorithm,
    checkCancelled: () -> Unit = {}
): String = when (algorithm) {
    DigestAlgorithm.SHA1 -> Files.newInputStream(this).use { input ->
        val digest = MessageDigest.getInstance("SHA-1")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            checkCancelled()
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        digest.digest().toHexString()
    }

    DigestAlgorithm.CURSEFORGE_MURMUR2 -> calculateCurseForgeFingerprint(this, checkCancelled).toString()
}

fun calculateCurseForgeFingerprint(
    path: Path,
    checkCancelled: () -> Unit = {}
): Long = calculateCurseForgeFingerprint(
    openInput = { Files.newInputStream(path) },
    checkCancelled = checkCancelled
)

fun calculateCurseForgeFingerprint(
    bytes: ByteArray,
    checkCancelled: () -> Unit = {}
): Long = calculateCurseForgeFingerprint(
    openInput = { ByteArrayInputStream(bytes) },
    checkCancelled = checkCancelled
)

private fun calculateCurseForgeFingerprint(
    openInput: () -> InputStream,
    checkCancelled: () -> Unit
): Long {
    val normalizedLength = openInput().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var count = 0u
        while (true) {
            checkCancelled()
            val read = input.read(buffer)
            if (read < 0) break
            for (index in 0 until read) {
                if (!buffer[index].isCurseForgeWhitespace()) count++
            }
        }
        count
    }
    if (normalizedLength == 0u) return 0L

    val multiplier = 1_540_483_477u
    var hash = 1u xor normalizedLength
    var block = 0u
    var shift = 0

    openInput().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            checkCancelled()
            val read = input.read(buffer)
            if (read < 0) break
            for (index in 0 until read) {
                val byte = buffer[index]
                if (byte.isCurseForgeWhitespace()) continue
                block = block or (byte.toUByte().toUInt() shl shift)
                shift += 8
                if (shift == 32) {
                    val mixed = block * multiplier
                    val remixed = (mixed xor (mixed shr 24)) * multiplier
                    hash = hash * multiplier xor remixed
                    block = 0u
                    shift = 0
                }
            }
        }
    }
    if (shift > 0) hash = (hash xor block) * multiplier

    hash = (hash xor (hash shr 13)) * multiplier
    hash = hash xor (hash shr 15)
    return hash.toLong()
}

private fun Byte.isCurseForgeWhitespace(): Boolean = when (toInt() and 0xFF) {
    9, 10, 13, 32 -> true
    else -> false
}

private fun ByteArray.toHexString(): String = joinToString("") { byte ->
    (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
}
