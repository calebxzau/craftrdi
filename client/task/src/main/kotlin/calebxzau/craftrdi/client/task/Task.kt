package calebxzau.craftrdi.client.task

import kotlin.uuid.Uuid

data class TaskProgress(
    val message: String,
    val stage: String? = null,
    val currentItem: String? = null,
    val completedUnits: Long? = null,
    val totalUnits: Long? = null
) {
    val fraction: Float?
        get() {
            val completed = completedUnits ?: return null
            val total = totalUnits?.takeIf { it > 0 } ?: return null
            return (completed.toDouble() / total).coerceIn(0.0, 1.0).toFloat()
        }
}

class TaskContext internal constructor(
    private val cancelled: () -> Boolean,
    private val emitProgress: (TaskProgress) -> Unit
) {
    fun emit(progress: TaskProgress) = emitProgress(progress)

    fun ensureActive() {
        if (cancelled()) throw TaskCancelledException()
    }
}

enum class TaskStatus {
    QUEUED,
    RUNNING,
    CANCELLING,
    DONE,
    FAILED,
    CANCELLED;

    val isActive: Boolean
        get() = this == QUEUED || this == RUNNING || this == CANCELLING

    val isTerminal: Boolean
        get() = this == DONE || this == FAILED || this == CANCELLED
}

data class TaskSnapshot(
    val taskId: String,
    val taskTitle: String,
    val status: TaskStatus = TaskStatus.QUEUED,
    val progress: TaskProgress = TaskProgress("准备中"),
    val errorMessage: String? = null,
    val progressByPath: Map<String, TaskProgress> = emptyMap(),
    val donePaths: Set<String> = emptySet()
)

data class TaskEntry(
    val runId: String,
    val task: Task,
    val dedupeKey: String?,
    val snapshot: TaskSnapshot,
    val createdAt: Long,
    val startedAt: Long? = null,
    val finishedAt: Long? = null
) {
    val status: TaskStatus
        get() = snapshot.status
}

data class TaskSubmission(
    val runId: String,
    val submitted: Boolean
)

sealed interface Task {
    val id: String
    val title: String
    val cancellable: Boolean

    data class Leaf(
        override val title: String,
        override val id: String = newTaskId(),
        override val cancellable: Boolean = true,
        val action: suspend (TaskContext) -> Unit
    ) : Task

    data class Sequence(
        override val title: String,
        val children: List<Task>,
        override val id: String = newTaskId(),
        override val cancellable: Boolean = true
    ) : Task

    data class Group(
        override val title: String,
        val children: List<Task>,
        val parallelism: Int = Runtime.getRuntime().availableProcessors(),
        override val id: String = newTaskId(),
        override val cancellable: Boolean = true
    ) : Task
}

class TaskCancelledException(message: String = "任务已取消") : RuntimeException(message)

fun newTaskId(): String = Uuid.generateV7().toString()

internal fun taskPathKey(path: List<String>): String = path.joinToString(" / ")

internal fun taskChildPathSegment(task: Task, index: Int): String = "${task.id}#$index"
