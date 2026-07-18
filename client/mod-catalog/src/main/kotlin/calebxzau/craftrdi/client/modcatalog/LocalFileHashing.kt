package calebxzau.craftrdi.client.modcatalog

import calebxzau.craftrdi.client.download.calculateCurseForgeFingerprint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

internal suspend fun hashLocalFile(path: Path): LocalFileHashes = withContext(Dispatchers.IO) {
    val context = currentCoroutineContext()
    val sha1 = MessageDigest.getInstance("SHA-1")
    Files.newInputStream(path).use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            context.ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            sha1.update(buffer, 0, read)
        }
    }
    LocalFileHashes(
        path = path,
        sha1 = sha1.digest().toHexString(),
        curseForgeFingerprint = calculateCurseForgeFingerprint(path) { context.ensureActive() }
    )
}

private fun ByteArray.toHexString(): String = joinToString("") { byte ->
    (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
}
