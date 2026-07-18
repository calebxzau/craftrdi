package calebxzau.craftrdi.client.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.swing.filechooser.FileSystemView

fun interface ConsoleLogExporter {
    suspend fun export(lines: List<String>): Result<Path>
}

class DesktopConsoleLogExporter : ConsoleLogExporter {
    override suspend fun export(lines: List<String>): Result<Path> = withContext(Dispatchers.IO) {
        try {
            val desktop = FileSystemView.getFileSystemView().homeDirectory.toPath()
            check(Files.isDirectory(desktop)) { "找不到桌面目录" }

            val file = nextAvailableFile(desktop)
            Files.writeString(
                file,
                lines.joinToString(separator = "\n", postfix = "\n"),
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE,
            )
            Result.success(file)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }

    private fun nextAvailableFile(desktop: Path): Path {
        val baseName = "craftrdi_console_${FILE_TIME_FORMAT.format(LocalDateTime.now())}"
        var file = desktop.resolve("$baseName.txt")
        var suffix = 2
        while (Files.exists(file)) {
            file = desktop.resolve("${baseName}_$suffix.txt")
            suffix++
        }
        return file
    }

    private companion object {
        val FILE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
    }
}
