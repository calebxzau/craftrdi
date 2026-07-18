package calebxzau.craftrdi.client.task

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TaskManagerTest {
    @Test
    fun limitsTopLevelConcurrency() = runTest {
        val release = CompletableDeferred<Unit>()
        val manager = TaskManager(scope = backgroundScope, maxTopLevelTasks = 2)

        repeat(3) { index ->
            manager.submit(Task.Leaf("task-$index") { release.await() })
        }
        assertEquals(2, manager.entries.value.count { it.status == TaskStatus.RUNNING })
        assertEquals(1, manager.entries.value.count { it.status == TaskStatus.QUEUED })

        release.complete(Unit)
        val finished = manager.entries.first { entries -> entries.count { it.status == TaskStatus.DONE } == 3 }
        assertEquals(3, finished.count { it.status == TaskStatus.DONE })
    }

    @Test
    fun reusesActiveDedupeKey() = runTest {
        val release = CompletableDeferred<Unit>()
        val manager = TaskManager(scope = backgroundScope)
        val task = Task.Leaf("install") { release.await() }

        val first = manager.submit(task, dedupeKey = "modpack-install:rdi")
        val second = manager.submit(task, dedupeKey = "modpack-install:rdi")

        assertEquals(first.runId, second.runId)
        assertTrue(first.submitted)
        assertTrue(!second.submitted)
        assertEquals(1, manager.entries.value.size)
        release.complete(Unit)
    }

    @Test
    fun storesStructuredProgress() = runTest {
        val manager = TaskManager(scope = backgroundScope)
        val runId = manager.submit(
            Task.Leaf("copy") { context ->
                context.emit(
                    TaskProgress(
                        message = "已复制 5/10",
                        currentItem = "mods/example.jar",
                        completedUnits = 5,
                        totalUnits = 10
                    )
                )
            }
        )

        val entry = manager.entries.first { entries ->
            entries.firstOrNull { it.runId == runId.runId }?.status?.isTerminal == true
        }.first { it.runId == runId.runId }
        val progress = entry.snapshot.progressByPath.values.single()
        assertEquals("mods/example.jar", progress.currentItem)
        assertEquals(0.5f, progress.fraction)
        assertNotEquals(TaskStatus.FAILED, entry.status)
    }

    @Test
    fun cancellationRunsTaskCleanup() = runTest {
        val started = CompletableDeferred<Unit>()
        val cleaned = CompletableDeferred<Unit>()
        val manager = TaskManager(scope = backgroundScope)
        val runId = manager.submit(
            Task.Leaf("copy") {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    cleaned.complete(Unit)
                }
            }
        )
        started.await()

        manager.cancel(runId.runId)
        val entry = manager.entries.first { entries ->
            entries.firstOrNull { it.runId == runId.runId }?.status?.isTerminal == true
        }.first { it.runId == runId.runId }

        cleaned.await()
        assertTrue(cleaned.isCompleted)
        assertEquals(TaskStatus.CANCELLED, entry.status)
    }
}
