package calebxzau.craftrdi.client.platform

import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path

fun interface ExternalBrowser {
    fun open(url: String): Result<Unit>
}

class DesktopExternalBrowser : ExternalBrowser {
    override fun open(url: String): Result<Unit> = runCatching {
        check(Desktop.isDesktopSupported()) { "Desktop integration is unavailable" }
        val desktop = Desktop.getDesktop()
        check(desktop.isSupported(Desktop.Action.BROWSE)) { "Browser integration is unavailable" }
        desktop.browse(URI(url))
    }
}

fun interface DirectoryOpener {
    fun open(directory: Path): Result<Unit>
}

class DesktopDirectoryOpener : DirectoryOpener {
    override fun open(directory: Path): Result<Unit> = runCatching {
        require(Files.isDirectory(directory)) { "找不到整合包安装目录：$directory" }
        check(Desktop.isDesktopSupported()) { "桌面集成不可用" }
        val desktop = Desktop.getDesktop()
        check(desktop.isSupported(Desktop.Action.OPEN)) { "文件管理器不可用" }
        desktop.open(directory.toFile())
    }
}

fun interface ClipboardService {
    fun copy(text: String): Result<Unit>
}

class DesktopClipboardService : ClipboardService {
    override fun copy(text: String): Result<Unit> = runCatching {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
    }
}
