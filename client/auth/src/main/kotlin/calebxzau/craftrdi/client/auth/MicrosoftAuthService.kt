package calebxzau.craftrdi.client.auth

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import net.raphimc.minecraftauth.MinecraftAuth
import net.raphimc.minecraftauth.java.JavaAuthManager
import net.raphimc.minecraftauth.java.exception.MinecraftProfileNotFoundException
import net.raphimc.minecraftauth.msa.model.MsaDeviceCode
import net.raphimc.minecraftauth.msa.service.impl.DeviceCodeMsaAuthService
import net.raphimc.minecraftauth.msa.service.util.ParamMsaAuthServiceSupplier
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeoutException
import java.util.function.Consumer
import kotlin.coroutines.cancellation.CancellationException

interface MicrosoftAuthService {
    suspend fun authenticate(
        onDeviceCode: (MicrosoftDeviceCode) -> Unit
    ): MicrosoftAuthResult
}

class RaphimcMicrosoftAuthService internal constructor(
    private val runner: MicrosoftAuthRunner = RaphimcMicrosoftAuthRunner
) : MicrosoftAuthService {
    private val logger = KotlinLogging.logger {}

    override suspend fun authenticate(
        onDeviceCode: (MicrosoftDeviceCode) -> Unit
    ): MicrosoftAuthResult = try {
        val account = runInterruptible(Dispatchers.IO) {
            runner.authenticate(onDeviceCode)
        }
        MicrosoftAuthResult.Success(account)
    } catch (cause: CancellationException) {
        throw cause
    } catch (cause: MinecraftProfileNotFoundException) {
        failure(MicrosoftAuthFailureKind.NO_MINECRAFT_PROFILE, NO_PROFILE_MESSAGE, cause)
    } catch (cause: TimeoutException) {
        failure(MicrosoftAuthFailureKind.TIMEOUT, TIMEOUT_MESSAGE, cause)
    } catch (cause: InterruptedException) {
        failure(MicrosoftAuthFailureKind.CANCELLED, CANCELLED_MESSAGE, cause)
    } catch (cause: IOException) {
        failure(MicrosoftAuthFailureKind.NETWORK, NETWORK_MESSAGE, cause)
    } catch (cause: Exception) {
        failure(MicrosoftAuthFailureKind.UNKNOWN, UNKNOWN_MESSAGE, cause)
    }

    private fun failure(
        kind: MicrosoftAuthFailureKind,
        message: String,
        cause: Exception
    ): MicrosoftAuthResult.Failure {
        logger.warn { "Microsoft authentication failed: ${cause::class.simpleName}" }
        return MicrosoftAuthResult.Failure(kind, message)
    }

    companion object {
        fun create(): RaphimcMicrosoftAuthService = RaphimcMicrosoftAuthService()

        const val TIMEOUT_MESSAGE = "微软登录已超时"
        const val CANCELLED_MESSAGE = "微软登录已取消"
        const val NETWORK_MESSAGE = "无法连接微软认证服务"
        const val NO_PROFILE_MESSAGE = "此微软账号没有可用的 Minecraft Java 版角色"
        const val UNKNOWN_MESSAGE = "微软账号登录失败，请重试"
    }
}

internal fun interface MicrosoftAuthRunner {
    fun authenticate(onDeviceCode: (MicrosoftDeviceCode) -> Unit): MicrosoftMinecraftAccount
}

private object RaphimcMicrosoftAuthRunner : MicrosoftAuthRunner {
    override fun authenticate(
        onDeviceCode: (MicrosoftDeviceCode) -> Unit
    ): MicrosoftMinecraftAccount {
        val manager = JavaAuthManager.create(MinecraftAuth.createHttpClient(USER_AGENT))
            .login(
                ParamMsaAuthServiceSupplier<Consumer<MsaDeviceCode>> { httpClient, config, callback ->
                    DeviceCodeMsaAuthService(
                        httpClient,
                        config,
                        callback,
                        MICROSOFT_LOGIN_TIMEOUT_MILLIS
                    )
                },
                Consumer { deviceCode -> onDeviceCode(deviceCode.toMicrosoftDeviceCode()) }
            )
        val profile = manager.minecraftProfile.upToDate
        val token = manager.minecraftToken.upToDate
        return MicrosoftMinecraftAccount(
            uuid = profile.id.toString(),
            name = profile.name,
            accessToken = token.token
        )
    }

    private const val USER_AGENT = "craftrdi-client/0.1.0"
    private const val MICROSOFT_LOGIN_TIMEOUT_MILLIS = 10 * 60 * 1000
}

internal fun MsaDeviceCode.toMicrosoftDeviceCode() = MicrosoftDeviceCode(
    verificationUrl = verificationUri,
    directVerificationUrl = directVerificationUri,
    userCode = userCode,
    expiresAt = Instant.ofEpochMilli(expireTimeMs)
)
