package calebxzau.craftrdi.client.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.awt.FileDialog
import java.awt.Frame
import java.io.FilenameFilter
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
import java.nio.file.Path
import javax.swing.JPanel

fun selectModJarFiles(): List<Path> {
    val dialog = FileDialog(null as Frame?, "选择Mod JAR", FileDialog.LOAD)
    dialog.isMultipleMode = true
    dialog.file = "*.jar"
    dialog.isVisible = true
    return dialog.files.map { it.toPath() }
}

fun selectModpackArchive(): Path? {
    val dialog = FileDialog(null as Frame?, "选择整合包安装包", FileDialog.LOAD)
    dialog.filenameFilter = FilenameFilter { _, name ->
        name.endsWith(".zip", ignoreCase = true) || name.endsWith(".mrpack", ignoreCase = true)
    }
    dialog.isVisible = true
    return dialog.files.singleOrNull()?.toPath()
}

@Composable
fun ModJarDropTarget(onFiles: (List<Path>) -> Unit) {
    val currentOnFiles by rememberUpdatedState(onFiles)
    Box(
        Modifier.fillMaxWidth().height(100.dp).clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        SwingPanel(
            background = Color.Transparent,
            factory = {
                JPanel().apply {
                    isOpaque = false
                    dropTarget = DropTarget(this, DnDConstants.ACTION_COPY, object : DropTargetAdapter() {
                        override fun drop(event: DropTargetDropEvent) {
                            if (!event.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                                event.rejectDrop()
                                return
                            }
                            event.acceptDrop(DnDConstants.ACTION_COPY)
                            @Suppress("UNCHECKED_CAST")
                            val files = event.transferable.getTransferData(DataFlavor.javaFileListFlavor) as List<java.io.File>
                            currentOnFiles(files.map(java.io.File::toPath))
                            event.dropComplete(true)
                        }
                    }, true)
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        Text("拖放JAR文件到这里", fontWeight = FontWeight.SemiBold)
    }
}
