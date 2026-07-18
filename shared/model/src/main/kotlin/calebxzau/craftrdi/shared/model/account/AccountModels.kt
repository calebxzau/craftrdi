package calebxzau.craftrdi.shared.model.account

import calebxzau.craftrdi.shared.model.system.HwSpec
import kotlinx.serialization.Serializable

const val DEFAULT_SKIN_URL =
    "https://littleskin.cn/textures/526fe866ed25a7ee1cf894b81a2199aaa03f139803623a25a793f6ae57e22f02"

@Serializable
data class AccountClothDto(
    val isSlim: Boolean = true,
    val skin: String = DEFAULT_SKIN_URL,
    val cape: String? = null
)

@Serializable
data class MsaCredentialsDto(
    val uuid: String,
    val accessToken: String
)

@Serializable
data class AccountRegisterRequest(
    val name: String,
    val qq: String,
    val pwd: String,
    val msa: MsaCredentialsDto? = null,
    val hwSpec: HwSpec? = null
)

@Serializable
data class AccountLoginRequest(
    val usr: String,
    val pwd: String,
    val hwSpec: HwSpec? = null
)

@Serializable
data class AccountSkinRequest(
    val isSlim: Boolean = false,
    val skin: String,
    val cape: String? = null
)

@Serializable
data class AccountProfileUpdateRequest(
    val name: String? = null,
    val qq: String? = null,
    val pwd: String? = null
)

@Serializable
data class AccountResetPasswordByMsaRequest(
    val qq: String,
    val msa: MsaCredentialsDto,
    val newPwd: String
)

@Serializable
data class AccountDeleteRequest(
    val pwd: String
)

@Serializable
data class AccountDto(
    val id: String,
    val name: String,
    val qq: String,
    val msid: String?,
    val cloth: AccountClothDto
)

@Serializable
data class AccountPublicDto(
    val id: String,
    val name: String,
    val cloth: AccountClothDto
)

@Serializable
data class AccountLoginResponse(
    val account: AccountDto,
    val token: String
)
