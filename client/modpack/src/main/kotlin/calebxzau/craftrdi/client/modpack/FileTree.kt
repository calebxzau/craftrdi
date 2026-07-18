package calebxzau.craftrdi.client.modpack

import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

internal fun pathExists(path: Path): Boolean = Files.exists(path, NOFOLLOW_LINKS)

internal fun movePath(source: Path, target: Path) {
    try {
        Files.move(source, target, ATOMIC_MOVE)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(source, target)
    }
}

internal fun deleteRecursively(path: Path) {
    if (!pathExists(path)) return
    Files.walk(path).use { paths ->
        paths.sorted(Comparator.reverseOrder<Path>()).forEach { Files.deleteIfExists(it) }
    }
}
