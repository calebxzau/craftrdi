package calebxzau.craftrdi.client.auth

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.raphimc.minecraftauth.msa.model.MsaDeviceCode
import java.io.IOException
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MicrosoftAuthServiceTest {
    @Test
    fun mapsDeviceCodeFields() {
        val model = MsaDeviceCode(
            1_800_000L,
            5_000L,
            "device-code",
            "ABCD-EFGH",
            "https://microsoft.com/link"
        ).toMicrosoftDeviceCode()

        assertEquals("https://microsoft.com/link", model.verificationUrl)
        assertEquals("https://microsoft.com/link?otc=ABCD-EFGH", model.directVerificationUrl)
        assertEquals("ABCD-EFGH", model.userCode)
        assertEquals(Instant.ofEpochMilli(1_800_000L), model.expiresAt)
    }

    @Test
    fun returnsAccountAndForwardsDeviceCode() = runTest {
        val deviceCode = MicrosoftDeviceCode(
            verificationUrl = "https://microsoft.com/link",
            directVerificationUrl = "https://microsoft.com/link?otc=CODE",
            userCode = "CODE",
            expiresAt = Instant.ofEpochMilli(1_800_000L)
        )
        val account = MicrosoftMinecraftAccount(
            uuid = "00000000-0000-0000-0000-000000000001",
            name = "player",
            accessToken = "minecraft-token"
        )
        val service = RaphimcMicrosoftAuthService(
            MicrosoftAuthRunner { callback ->
                callback(deviceCode)
                account
            }
        )
        var receivedCode: MicrosoftDeviceCode? = null

        val result = service.authenticate { receivedCode = it }

        assertEquals(deviceCode, receivedCode)
        assertEquals(account, assertIs<MicrosoftAuthResult.Success>(result).account)
    }

    @Test
    fun mapsKnownFailures() = runTest {
        val timeout = authenticateFailure(TimeoutException())
        val network = authenticateFailure(IOException("offline"))
        val unknown = authenticateFailure(IllegalStateException("unexpected"))

        assertEquals(MicrosoftAuthFailureKind.TIMEOUT, timeout.kind)
        assertEquals(RaphimcMicrosoftAuthService.TIMEOUT_MESSAGE, timeout.message)
        assertEquals(MicrosoftAuthFailureKind.NETWORK, network.kind)
        assertEquals(RaphimcMicrosoftAuthService.NETWORK_MESSAGE, network.message)
        assertEquals(MicrosoftAuthFailureKind.UNKNOWN, unknown.kind)
        assertEquals(RaphimcMicrosoftAuthService.UNKNOWN_MESSAGE, unknown.message)
    }

    @Test
    fun cancellationInterruptsBlockingAuthentication() = runTest {
        val started = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val service = RaphimcMicrosoftAuthService(
            MicrosoftAuthRunner {
                started.countDown()
                try {
                    Thread.sleep(Long.MAX_VALUE)
                } catch (cause: InterruptedException) {
                    interrupted.countDown()
                    throw cause
                }
                error("Authentication should have been interrupted")
            }
        )
        val job = launch { service.authenticate {} }
        runCurrent()
        assertTrue(started.await(2, TimeUnit.SECONDS))

        job.cancelAndJoin()

        assertTrue(interrupted.await(2, TimeUnit.SECONDS))
    }

    private suspend fun authenticateFailure(cause: Exception): MicrosoftAuthResult.Failure {
        val service = RaphimcMicrosoftAuthService(MicrosoftAuthRunner { throw cause })
        return assertIs<MicrosoftAuthResult.Failure>(service.authenticate {})
    }
}
