package calebxzau.craftrdi.client.game

import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.nio.file.Path
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ParallelMcDirectorySourceTest {
    @Test
    fun findsMinecraftDirectoriesWithoutEnteringThemOrReparsePoints() = runTest {
        val root = Path.of("C:/")
        val minecraft = root.resolve("Games/.minecraft")
        val reparsePoint = root.resolve("LinkedGames")
        val enumerator = FakeEnumerator(
            mapOf(
                root to listOf(
                    McDirectoryEntry(root.resolve("Games"), reparsePoint = false),
                    McDirectoryEntry(reparsePoint, reparsePoint = true)
                ),
                root.resolve("Games") to listOf(
                    McDirectoryEntry(minecraft, reparsePoint = false)
                ),
                minecraft to listOf(
                    McDirectoryEntry(minecraft.resolve("nested"), reparsePoint = false)
                )
            )
        )
        val source = ParallelMcDirectorySource(enumerator, enumerator)
        val found = Collections.synchronizedList(mutableListOf<Path>())

        val result = source.find(listOf(root), parallelism = 4) { found.add(it) }

        assertTrue(result.completed)
        assertEquals(listOf(minecraft), found)
        assertEquals(0, enumerator.calls.count { it == minecraft })
        assertEquals(0, enumerator.calls.count { it == reparsePoint })
    }

    @Test
    fun fallsBackPerDirectory() = runTest {
        val root = Path.of("D:/")
        val minecraft = root.resolve(".minecraft")
        val primary = object : McDirectoryEnumerator {
            override fun childDirectories(directory: Path): List<McDirectoryEntry> {
                throw IOException("native unavailable")
            }
        }
        val fallback = FakeEnumerator(
            mapOf(root to listOf(McDirectoryEntry(minecraft, reparsePoint = false)))
        )
        val found = Collections.synchronizedList(mutableListOf<Path>())

        val result = ParallelMcDirectorySource(primary, fallback)
            .find(listOf(root), parallelism = 2) { found.add(it) }

        assertTrue(result.completed)
        assertEquals(listOf(minecraft), found)
    }

    private class FakeEnumerator(
        private val entries: Map<Path, List<McDirectoryEntry>>
    ) : McDirectoryEnumerator {
        val calls = mutableListOf<Path>()

        override fun childDirectories(directory: Path): List<McDirectoryEntry> {
            synchronized(calls) {
                calls.add(directory)
            }
            return entries[directory].orEmpty()
        }
    }
}
