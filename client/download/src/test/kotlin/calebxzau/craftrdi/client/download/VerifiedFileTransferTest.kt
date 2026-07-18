package calebxzau.craftrdi.client.download

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import java.nio.file.Files

class VerifiedFileTransferTest {
    @Test
    fun copiesOnlyWhenSourceMatchesExpectation() = runTest {
        val root = Files.createTempDirectory("verified-copy")
        val source = root.resolve("source.jar")
        val target = root.resolve("target.jar")
        source.writeText("hello")
        val transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("network not expected") }))

        transfer.copyVerified(
            source = source,
            target = target,
            expectation = FileExpectation(
                size = 5,
                sha1 = "aaf4c61ddcc5e8a2dabede0f3b482cd9aea9434d"
            )
        )

        assertEquals("hello", target.readText())
        assertTrue(transfer.isValid(target, FileExpectation(5, "aaf4c61ddcc5e8a2dabede0f3b482cd9aea9434d")))
    }

    @Test
    fun cancellationStopsNetworkRetriesImmediately() = runTest {
        val target = Files.createTempDirectory("verified-download-cancel").resolve("target.jar")
        var requests = 0
        var cancellationChecks = 0
        val transfer = VerifiedFileTransfer(HttpClient(MockEngine {
            requests++
            error("network failure")
        }))

        assertFailsWith<TestCancellation> {
            transfer.downloadVerified(
                urls = listOf("https://example.invalid/file.jar"),
                target = target,
                expectation = FileExpectation(size = 5),
                checkCancelled = {
                    cancellationChecks++
                    if (cancellationChecks >= 2) throw TestCancellation()
                }
            )
        }

        assertEquals(1, requests)
    }
}

private class TestCancellation : RuntimeException()
