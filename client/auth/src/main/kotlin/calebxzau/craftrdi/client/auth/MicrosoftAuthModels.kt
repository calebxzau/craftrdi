package calebxzau.craftrdi.client.auth

import java.time.Instant

data class MicrosoftDeviceCode(
    val verificationUrl: String,
    val directVerificationUrl: String,
    val userCode: String,
    val expiresAt: Instant
)

data class MicrosoftMinecraftAccount(
    val uuid: String,
    val name: String,
    val accessToken: String
) {
    override fun toString(): String =
        "MicrosoftMinecraftAccount(uuid=$uuid, name=$name, accessToken=<redacted>)"
}

sealed interface MicrosoftAuthResult {
    data class Success(val account: MicrosoftMinecraftAccount) : MicrosoftAuthResult
    data class Failure(
        val kind: MicrosoftAuthFailureKind,
        val message: String
    ) : MicrosoftAuthResult
}

enum class MicrosoftAuthFailureKind {
    TIMEOUT,
    CANCELLED,
    NETWORK,
    NO_MINECRAFT_PROFILE,
    UNKNOWN
}
