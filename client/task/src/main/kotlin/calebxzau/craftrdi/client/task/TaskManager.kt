package calebxzau.craftrdi.client.task

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

interface TaskQueue {
    fun submit(task: Task, dedupeKey: String? = null): TaskSubmission
    fun activeEntry(dedupeKey: String): TaskEntry?
    fun cancel(runId: String, message: String = "任务已取消") = Unit
    fun entry(runId: String): TaskEntry?
}

class TaskManager(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val maxTopLevelTasks: Int = 8,
    private val now: () -> Long = System::currentTimeMillis,
    private val newRunId: () -> String = ::newTaskId
) : TaskQueue {
    private val lock = Any()
    private val controllers = linkedMapOf<String, TaskController>()
    private val watcherJobs = linkedMapOf<String, Job>()
    private val _entries = MutableStateFlow<List<TaskEntry>>(emptyList())

    val entries: StateFlow<List<TaskEntry>> = _entries.asStateFlow()

    override fun submit(task: Task, dedupeKey: String?): TaskSubmission {
        synchronized(lock) {
            if (!dedupeKey.isNullOrBlank()) {
                entries.value.firstOrNull {
                    it.dedupeKey == dedupeKey && it.status.isActive
                }?.let { return TaskSubmission(it.runId, submitted = false) }
            }

            val runId = newRunId()
            val controller = TaskController(
                task = task,
                scope = scope
            )
            val entry = TaskEntry(
                runId = runId,
                task = task,
                dedupeKey = dedupeKey,
                snapshot = controller.state.value,
                createdAt = now()
            )
            controllers[runId] = controller
            _entries.value = listOf(entry) + _entries.value
            watcherJobs[runId] = scope.launch {
                controller.state.collectLatest { snapshot ->
                    updateEntry(runId, snapshot)
                    if (snapshot.status.isTerminal) startQueuedTasks()
                }
            }
            startQueuedTasks()
            return TaskSubmission(runId, submitted = true)
        }
    }

    override fun cancel(runId: String, message: String) {
        synchronized(lock) {
            controllers[runId]?.cancel(message)
        }
    }

    fun remove(runId: String) {
        synchronized(lock) {
            val entry = entries.value.firstOrNull { it.runId == runId } ?: return
            if (entry.status.isActive) return
            watcherJobs.remove(runId)?.cancel()
            controllers.remove(runId)
            _entries.value = entries.value.filterNot { it.runId == runId }
        }
    }

    fun clearFinished() {
        entries.value.filter { it.status.isTerminal }.forEach { remove(it.runId) }
    }

    override fun entry(runId: String): TaskEntry? = entries.value.firstOrNull { it.runId == runId }

    override fun activeEntry(dedupeKey: String): TaskEntry? =
        entries.value.firstOrNull { it.dedupeKey == dedupeKey && it.status.isActive }

    suspend fun shutdownAndJoin(message: String = "应用关闭，任务已终止") {
        synchronized(lock) {
            entries.value
                .filter { it.status.isActive }
                .mapNotNull { controllers[it.runId] }
                .forEach { it.cancel(message) }
        }
        entries.first { current -> current.none { it.status.isActive } }
        scope.cancel()
    }

    private fun startQueuedTasks() {
        synchronized(lock) {
            var available = maxTopLevelTasks.coerceAtLeast(1) -
                entries.value.count { it.status == TaskStatus.RUNNING || it.status == TaskStatus.CANCELLING }
            if (available <= 0) return

            entries.value.asReversed()
                .filter { it.status == TaskStatus.QUEUED }
                .forEach { entry ->
                    if (available <= 0) return
                    val controller = controllers[entry.runId] ?: return@forEach
                    if (controller.start()) {
                        updateEntry(entry.runId, controller.state.value)
                        available--
                    }
                }
        }
    }

    private fun updateEntry(runId: String, snapshot: TaskSnapshot) {
        _entries.update { current ->
            current.map { entry ->
                if (entry.runId != runId) return@map entry
                entry.copy(
                    snapshot = snapshot,
                    startedAt = entry.startedAt ?: if (snapshot.status == TaskStatus.RUNNING) now() else null,
                    finishedAt = entry.finishedAt ?: if (snapshot.status.isTerminal) now() else null
                )
            }
        }
    }
}

object ClientTaskManager : TaskQueue {
    private val manager = TaskManager()

    val entries: StateFlow<List<TaskEntry>>
        get() = manager.entries

    override fun submit(task: Task, dedupeKey: String?): TaskSubmission = manager.submit(task, dedupeKey)

    override fun cancel(runId: String, message: String) = manager.cancel(runId, message)

    fun remove(runId: String) = manager.remove(runId)

    fun clearFinished() = manager.clearFinished()

    override fun entry(runId: String): TaskEntry? = manager.entry(runId)

    override fun activeEntry(dedupeKey: String): TaskEntry? = manager.activeEntry(dedupeKey)

    suspend fun shutdownAndJoin(message: String = "应用关闭，任务已终止") =
        manager.shutdownAndJoin(message)
}

private class TaskController(
    val task: Task,
    private val scope: CoroutineScope
) {
    private val lock = Any()
    private val _state = MutableStateFlow(
        TaskSnapshot(
            taskId = task.id,
            taskTitle = task.title
        )
    )
    private var job: Job? = null

    val state: StateFlow<TaskSnapshot> = _state.asStateFlow()

    fun start(): Boolean = synchronized(lock) {
        if (job != null || state.value.status != TaskStatus.QUEUED) return false
        _state.value = state.value.copy(
            status = TaskStatus.RUNNING,
            progress = TaskProgress("准备中"),
            errorMessage = null
        )
        val launchedJob = scope.launch { execute() }
        job = launchedJob
        launchedJob.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                _state.update { snapshot ->
                    if (snapshot.status != TaskStatus.CANCELLING) snapshot
                    else snapshot.copy(
                        status = TaskStatus.CANCELLED,
                        progress = snapshot.progress.copy(message = cause.message ?: "任务已取消"),
                        errorMessage = cause.message ?: "任务已取消"
                    )
                }
            }
            synchronized(lock) {
                if (job === launchedJob) job = null
            }
        }
        true
    }

    fun cancel(message: String) = synchronized(lock) {
        if (!task.cancellable) return@synchronized

        when (state.value.status) {
            TaskStatus.QUEUED -> _state.value = state.value.copy(
                status = TaskStatus.CANCELLED,
                progress = TaskProgress(message),
                errorMessage = message
            )

            TaskStatus.RUNNING -> {
                _state.value = state.value.copy(
                    status = TaskStatus.CANCELLING,
                    progress = state.value.progress.copy(message = "正在取消")
                )
                job?.cancel(CancellationException(message))
            }

            else -> Unit
        }
    }

    private suspend fun execute() {
        try {
            runTask(
                task = task,
                path = listOf(task.id),
                onProgress = { progress ->
                    _state.update { it.copy(progress = progress) }
                },
                onTaskProgress = { path, progress ->
                    val key = taskPathKey(path)
                    _state.update { snapshot ->
                        snapshot.copy(progressByPath = snapshot.progressByPath + (key to progress))
                    }
                },
                onTaskDone = { path ->
                    val key = taskPathKey(path)
                    _state.update { snapshot ->
                        snapshot.copy(donePaths = snapshot.donePaths + key)
                    }
                },
                cancelled = { state.value.status == TaskStatus.CANCELLING }
            )
            _state.update {
                it.copy(
                    status = TaskStatus.DONE,
                    progress = it.progress.copy(message = "完成"),
                    errorMessage = null
                )
            }
        } catch (exception: CancellationException) {
            _state.update {
                it.copy(
                    status = TaskStatus.CANCELLED,
                    progress = it.progress.copy(message = exception.message ?: "任务已取消"),
                    errorMessage = exception.message ?: "任务已取消"
                )
            }
        } catch (exception: TaskCancelledException) {
            _state.update {
                it.copy(
                    status = TaskStatus.CANCELLED,
                    progress = it.progress.copy(message = exception.message ?: "任务已取消"),
                    errorMessage = exception.message ?: "任务已取消"
                )
            }
        } catch (exception: Exception) {
            logger.error(exception) { "Task failed: ${task.title}" }
            _state.update {
                it.copy(
                    status = TaskStatus.FAILED,
                    errorMessage = exception.message ?: "任务失败"
                )
            }
        }
    }

    private companion object {
        val logger = KotlinLogging.logger {}
    }
}

private suspend fun runTask(
    task: Task,
    path: List<String>,
    onProgress: (TaskProgress) -> Unit,
    onTaskProgress: (List<String>, TaskProgress) -> Unit,
    onTaskDone: (List<String>) -> Unit,
    cancelled: () -> Boolean
) {
    coroutineContext.ensureActive()
    if (cancelled()) throw TaskCancelledException()

    when (task) {
        is Task.Leaf -> {
            val emit = throttleProgress { progress ->
                onProgress(progress)
                onTaskProgress(path, progress)
            }
            task.action(TaskContext(cancelled, emit))
            onTaskDone(path)
        }

        is Task.Sequence -> {
            task.children.forEachIndexed { index, child ->
                runTask(
                    task = child,
                    path = path + taskChildPathSegment(child, index),
                    onProgress = onProgress,
                    onTaskProgress = onTaskProgress,
                    onTaskDone = onTaskDone,
                    cancelled = cancelled
                )
            }
            onTaskDone(path)
        }

        is Task.Group -> {
            val completed = AtomicInteger(0)
            val total = task.children.size.toLong()
            val semaphore = Semaphore(task.parallelism.coerceAtLeast(1))
            coroutineScope {
                task.children.mapIndexed { index, child ->
                    async {
                        semaphore.withPermit {
                            runTask(
                                task = child,
                                path = path + taskChildPathSegment(child, index),
                                onProgress = onProgress,
                                onTaskProgress = onTaskProgress,
                                onTaskDone = onTaskDone,
                                cancelled = cancelled
                            )
                        }
                        val done = completed.incrementAndGet().toLong()
                        val progress = TaskProgress(
                            message = "已完成 $done/$total",
                            completedUnits = done,
                            totalUnits = total
                        )
                        onProgress(progress)
                        onTaskProgress(path, progress)
                    }
                }.awaitAll()
            }
            onTaskDone(path)
        }
    }
}

private fun throttleProgress(
    minIntervalMs: Long = 80,
    emit: (TaskProgress) -> Unit
): (TaskProgress) -> Unit {
    val lastEmit = AtomicLong(0)
    val lastProgress = AtomicReference<TaskProgress?>(null)
    return { progress ->
        val now = System.currentTimeMillis()
        val previous = lastProgress.get()
        val stageChanged = progress.stage != null && previous?.stage != progress.stage
        val phaseChanged = stageChanged || progress.completedUnits == null &&
            previous?.completedUnits == null && previous?.message != progress.message
        val terminal = progress.completedUnits != null && progress.completedUnits == progress.totalUnits
        if (phaseChanged || terminal || now - lastEmit.get() >= minIntervalMs) {
            lastEmit.set(now)
            lastProgress.set(progress)
            emit(progress)
        }
    }
}
