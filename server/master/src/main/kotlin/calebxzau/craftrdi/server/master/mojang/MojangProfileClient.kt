package calebxzau.craftrdi.server.master.mojang

import calebxzau.craftrdi.server.master.http.RequestError
import calebxzau.craftrdi.shared.model.account.AccountClothDto
import calebxzau.craftrdi.shared.model.account.MsaCredentialsDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.UUID

class MojangProfileClient {
    private val httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
    }

    suspend fun verify(credentials: MsaCredentialsDto): VerifiedMsaProfile =
        withContext(Dispatchers.IO) {
            verifyBlocking(credentials)
        }

    private fun verifyBlocking(credentials: MsaCredentialsDto): VerifiedMsaProfile {
        val uuid = runCatching { UUID.fromString(credentials.uuid) }
            .getOrElse { throw RequestError("微软账号UUID格式错误") }

        val request = HttpRequest.newBuilder(PROFILE_URI)
            .timeout(Duration.ofSeconds(10))
            .header("Authorization", "Bearer ${credentials.accessToken}")
            .GET()
            .build()

        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        } catch (_: HttpTimeoutException) {
            throw RequestError(SERVICE_UNAVAILABLE_MESSAGE)
        } catch (_: IOException) {
            throw RequestError(SERVICE_UNAVAILABLE_MESSAGE)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw RequestError(SERVICE_UNAVAILABLE_MESSAGE)
        }

        if (response.statusCode() !in 200..299) {
            if (response.statusCode() >= 500) {
                throw RequestError(SERVICE_UNAVAILABLE_MESSAGE)
            }
            throw RequestError("无效的MC会话，请重新登录")
        }

        val profile = runCatching {
            json.decodeFromString<MojangProfile>(response.body())
        }.getOrElse {
            throw RequestError(SERVICE_UNAVAILABLE_MESSAGE)
        }

        if (!profile.id.equals(uuid.toString().replace("-", ""), ignoreCase = true)) {
            throw RequestError("登录会话不匹配 请重试")
        }

        val skin = profile.skins.firstOrNull { it.state == "ACTIVE" }
            ?: profile.skins.firstOrNull()
        val cape = profile.capes.firstOrNull { it.state == "ACTIVE" }
            ?: profile.capes.firstOrNull()

        return VerifiedMsaProfile(
            uuid = uuid,
            cloth = AccountClothDto(
                isSlim = skin?.variant == "SLIM",
                skin = skin?.url ?: AccountClothDto().skin,
                cape = cape?.url
            )
        )
    }

    companion object {
        private val PROFILE_URI = URI.create("https://api.minecraftservices.com/minecraft/profile")
        private const val SERVICE_UNAVAILABLE_MESSAGE = "微软账号认证服务暂时不可用，请稍后重试"
    }
}

data class VerifiedMsaProfile(
    val uuid: UUID,
    val cloth: AccountClothDto
)

@Serializable
private data class MojangProfile(
    val id: String,
    val skins: List<MojangSkin> = emptyList(),
    val capes: List<MojangCape> = emptyList()
)

@Serializable
private data class MojangSkin(
    val state: String? = null,
    val url: String,
    val variant: String? = null
)

@Serializable
private data class MojangCape(
    val state: String? = null,
    val url: String
)
