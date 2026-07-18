package calebxzau.craftrdi.client.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
fun DownloadTaskAddedDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("开始下载了") },
        text = { Text("已添加到下载任务 点右上角\uF019查看进度") },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("确定") }
        }
    )
}
