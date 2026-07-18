package calebxzau.craftrdi.client.game

import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinDef.DWORD
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class WindowsMcDriveProvider : McDriveProvider {
    override fun fixedDrives(): List<Path> = File.listRoots()
        .asSequence()
        .filter { Kernel32.INSTANCE.GetDriveType(it.path) == WinBase.DRIVE_FIXED }
        .map(File::toPath)
        .toList()
}

class ParallelMcDirectorySource(
    private val primary: McDirectoryEnumerator = WindowsMcDirectoryEnumerator(),
    private val fallback: McDirectoryEnumerator = NioMcDirectoryEnumerator()
) : McDirectorySource {
    override suspend fun find(
        roots: List<Path>,
        parallelism: Int,
        onCandidate: suspend (Path) -> Unit
    ): McDirectoryScanResult = coroutineScope {
        if (roots.isEmpty()) return@coroutineScope McDirectoryScanResult()

        val queue = Channel<DirectoryWork>(Channel.UNLIMITED)
        val remaining = AtomicInteger(roots.size)
        val failedRoots = ConcurrentHashMap.newKeySet<Path>()
        roots.forEach { queue.send(DirectoryWork(it, it)) }

        val workers = List(parallelism) {
            launch {
                for (work in queue) {
                    try {
                        val entries = readChildren(work, failedRoots)
                        for (entry in entries) {
                            if (
                                entry.path.fileName?.toString()
                                    ?.equals(MC_DIR_NAME, ignoreCase = true) == true
                            ) {
                                onCandidate(entry.path)
                            } else if (!entry.reparsePoint) {
                                remaining.incrementAndGet()
                                queue.send(DirectoryWork(work.root, entry.path))
                            }
                        }
                    } finally {
                        if (remaining.decrementAndGet() == 0) queue.close()
                    }
                }
            }
        }
        workers.joinAll()
        McDirectoryScanResult(failedRoots)
    }

    private fun readChildren(
        work: DirectoryWork,
        failedRoots: MutableSet<Path>
    ): List<McDirectoryEntry> = try {
        primary.childDirectories(work.directory)
    } catch (_: Exception) {
        readFallback(work, failedRoots)
    } catch (_: LinkageError) {
        readFallback(work, failedRoots)
    }

    private fun readFallback(
        work: DirectoryWork,
        failedRoots: MutableSet<Path>
    ): List<McDirectoryEntry> =
        try {
            fallback.childDirectories(work.directory)
        } catch (_: Exception) {
            if (work.directory == work.root) failedRoots.add(work.root)
            emptyList()
        }

    private data class DirectoryWork(val root: Path, val directory: Path)

    private companion object {
        const val MC_DIR_NAME = ".minecraft"
    }
}

interface McDirectoryEnumerator {
    fun childDirectories(directory: Path): List<McDirectoryEntry>
}

data class McDirectoryEntry(
    val path: Path,
    val reparsePoint: Boolean
)

class WindowsMcDirectoryEnumerator : McDirectoryEnumerator {
    override fun childDirectories(directory: Path): List<McDirectoryEntry> {
        val data = WinBase.WIN32_FIND_DATA()
        val handle = Kernel32.INSTANCE.FindFirstFileEx(
            nativeSearchPath(directory),
            WinBase.FindExInfoBasic,
            data.pointer,
            WinBase.FindExSearchLimitToDirectories,
            Pointer.NULL,
            DWORD(FIND_FIRST_EX_LARGE_FETCH.toLong())
        )
        if (handle == WinBase.INVALID_HANDLE_VALUE) {
            val error = Kernel32.INSTANCE.GetLastError()
            if (error == ERROR_FILE_NOT_FOUND || error == ERROR_PATH_NOT_FOUND) return emptyList()
            throw IOException("FindFirstFileEx failed for $directory with error $error")
        }

        return try {
            buildList {
                while (true) {
                    data.read()
                    val name = data.getFileName()
                    if (
                        name != "." &&
                        name != ".." &&
                        data.dwFileAttributes and FILE_ATTRIBUTE_DIRECTORY != 0
                    ) {
                        add(
                            McDirectoryEntry(
                                path = directory.resolve(name),
                                reparsePoint = data.dwFileAttributes and FILE_ATTRIBUTE_REPARSE_POINT != 0
                            )
                        )
                    }

                    if (!Kernel32.INSTANCE.FindNextFile(handle, data.pointer)) {
                        val error = Kernel32.INSTANCE.GetLastError()
                        if (error != ERROR_NO_MORE_FILES) {
                            throw IOException("FindNextFile failed for $directory with error $error")
                        }
                        break
                    }
                }
            }
        } finally {
            Kernel32.INSTANCE.FindClose(handle)
        }
    }

    private fun nativeSearchPath(directory: Path): String {
        val path = directory.toAbsolutePath().normalize().toString().trimEnd('\\')
        val extendedPath = if (path.startsWith("\\\\")) {
            "\\\\?\\UNC\\${path.removePrefix("\\\\")}"
        } else {
            "\\\\?\\$path"
        }
        return "$extendedPath\\*"
    }

    private companion object {
        const val FIND_FIRST_EX_LARGE_FETCH = 0x2
        const val FILE_ATTRIBUTE_DIRECTORY = 0x10
        const val FILE_ATTRIBUTE_REPARSE_POINT = 0x400
        const val ERROR_FILE_NOT_FOUND = 2
        const val ERROR_PATH_NOT_FOUND = 3
        const val ERROR_NO_MORE_FILES = 18
    }
}

class NioMcDirectoryEnumerator : McDirectoryEnumerator {
    override fun childDirectories(directory: Path): List<McDirectoryEntry> =
        Files.newDirectoryStream(directory).use { entries ->
            buildList {
                for (entry in entries) {
                    try {
                        val attributes = Files.readAttributes(
                            entry,
                            BasicFileAttributes::class.java,
                            LinkOption.NOFOLLOW_LINKS
                        )
                        if (attributes.isDirectory || Files.isDirectory(entry)) {
                            add(
                                McDirectoryEntry(
                                    path = entry,
                                    reparsePoint = attributes.isSymbolicLink || attributes.isOther
                                )
                            )
                        }
                    } catch (_: IOException) {
                        continue
                    } catch (_: SecurityException) {
                        continue
                    }
                }
            }
        }
}

class FileSystemMcInstallationValidator : McInstallationValidator {
    override fun validate(path: Path, fixedDrives: List<Path>): McInstallationValidation {
        return try {
            val directoryName = path.fileName?.toString() ?: return McInstallationValidation.Invalid
            if (!directoryName.equals(MC_DIR_NAME, ignoreCase = true)) {
                return McInstallationValidation.Invalid
            }
            val realPath = path.toRealPath()
            if (!isLocal(realPath, fixedDrives) || !isDirectory(realPath)) {
                return McInstallationValidation.Invalid
            }
            for (requiredName in REQUIRED_DIRECTORIES) {
                val requiredDirectory = realPath.resolve(requiredName).toRealPath()
                if (!isLocal(requiredDirectory, fixedDrives) || !isDirectory(requiredDirectory)) {
                    return McInstallationValidation.Invalid
                }
            }
            val launcherProfiles = realPath.resolve(LAUNCHER_PROFILES).toRealPath()
            if (!isLocal(launcherProfiles, fixedDrives) || !isRegularFile(launcherProfiles)) {
                return McInstallationValidation.Invalid
            }
            McInstallationValidation.Valid(realPath)
        } catch (_: AccessDeniedException) {
            McInstallationValidation.Inaccessible
        } catch (_: NoSuchFileException) {
            McInstallationValidation.Invalid
        } catch (_: IOException) {
            McInstallationValidation.Inaccessible
        } catch (_: SecurityException) {
            McInstallationValidation.Inaccessible
        }
    }

    private fun isDirectory(path: Path): Boolean =
        Files.readAttributes(path, BasicFileAttributes::class.java).isDirectory

    private fun isRegularFile(path: Path): Boolean =
        Files.readAttributes(path, BasicFileAttributes::class.java).isRegularFile

    private fun isLocal(path: Path, fixedDrives: List<Path>): Boolean {
        val normalized = path.toAbsolutePath().normalize()
        return fixedDrives.any { normalized.startsWith(it.toAbsolutePath().normalize()) }
    }

    private companion object {
        const val MC_DIR_NAME = ".minecraft"
        const val LAUNCHER_PROFILES = "launcher_profiles.json"
        val REQUIRED_DIRECTORIES = listOf("assets", "libraries", "versions")
    }
}
