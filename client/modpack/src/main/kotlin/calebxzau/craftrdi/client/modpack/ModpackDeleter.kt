package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.task.ClientTaskManager
import calebxzau.craftrdi.client.task.Task
import calebxzau.craftrdi.client.task.TaskContext
import calebxzau.craftrdi.client.task.TaskProgress
import calebxzau.craftrdi.client.task.TaskQueue
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.name

class ModpackDeleter(
    private val store: ModpackStore,
    private val versionsDirectory: Path,
    private val taskQueue: TaskQueue = ClientTaskManager,
    private val isActive: (UUID) -> Boolean = { false }
) {
    fun delete(modpack: Modpack): Result<String> = runCatching {
        check(!isActive(modpack.id)) { "请先退出正在运行的整合包" }
        check(taskQueue.activeEntry(ModpackModManager.dedupeKey(modpack.id)) == null) { "请先等待Mod任务结束" }
        val dedupeKey = deletionDedupeKey(modpack.id)
        check(taskQueue.activeEntry(dedupeKey) == null) { "整合包正在删除" }
        val submission = taskQueue.submit(createTask(modpack), dedupeKey)
        check(submission.submitted) { "整合包正在删除" }
        submission.runId
    }

    suspend fun recoverStaleDeletingDirectories() {
        if (!Files.isDirectory(versionsDirectory)) return
        val deletingDirectories = Files.list(versionsDirectory).use { paths ->
            paths.filter { it.name.endsWith(DELETING_SUFFIX) }
                .toList()
        }
        for (deletingDirectory in deletingDirectories) {
            recoverDeletingDirectory(deletingDirectory)
        }
    }

    private fun createTask(modpack: Modpack): Task = Task.Leaf(
        title = "删除整合包：${modpack.name}",
        cancellable = false
    ) { context ->
        deleteFiles(modpack, context)
    }

    private suspend fun deleteFiles(modpack: Modpack, context: TaskContext) {
        val targetDirectory = versionsDirectory.resolve(modpack.id.toString())
        val deletingDirectory = versionsDirectory.resolve("${modpack.id}$DELETING_SUFFIX")
        var staged = false

        context.emit(TaskProgress(message = "正在准备", stage = "准备"))
        if (pathExists(targetDirectory)) {
            deleteRecursively(deletingDirectory)
            movePath(targetDirectory, deletingDirectory)
            staged = true
        }

        try {
            context.emit(TaskProgress(message = "正在删除记录", stage = "删除记录"))
            store.delete(modpack.id).getOrThrow()
        } catch (error: Exception) {
            if (staged && pathExists(deletingDirectory)) {
                movePath(deletingDirectory, targetDirectory)
            }
            throw error
        }

        if (staged) {
            context.emit(TaskProgress(message = "正在清理文件", stage = "清理文件"))
            try {
                deleteRecursively(deletingDirectory)
            } catch (error: Exception) {
                throw IllegalStateException(PARTIAL_CLEANUP_MESSAGE, error)
            }
        }

        context.emit(TaskProgress(message = "删除完成", stage = "完成"))
    }

    private suspend fun recoverDeletingDirectory(deletingDirectory: Path) {
        val idText = deletingDirectory.name.removeSuffix(DELETING_SUFFIX)
        val id = runCatching { UUID.fromString(idText) }.getOrNull()
        if (id == null) {
            deleteRecursively(deletingDirectory)
            return
        }

        val targetDirectory = versionsDirectory.resolve(id.toString())
        val recordExists = store.find(id).getOrThrow() != null
        if (recordExists && !pathExists(targetDirectory)) {
            movePath(deletingDirectory, targetDirectory)
        } else {
            deleteRecursively(deletingDirectory)
        }
    }

    companion object {
        const val PARTIAL_CLEANUP_MESSAGE = "整合包记录已删除，但部分文件清理失败"
        private const val DELETING_SUFFIX = ".deleting"

        fun deletionDedupeKey(id: UUID): String = "modpack-delete:$id"
    }
}
