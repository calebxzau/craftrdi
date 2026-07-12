package calebxzau.craftrdi.client.platform

import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI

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

fun interface ClipboardService {
    fun copy(text: String): Result<Unit>
}

class DesktopClipboardService : ClipboardService {
    override fun copy(text: String): Result<Unit> = runCatching {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
    }
}
