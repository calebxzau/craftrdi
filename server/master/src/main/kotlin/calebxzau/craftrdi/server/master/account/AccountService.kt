package calebxzau.craftrdi.server.master.account

import calebxzau.craftrdi.server.master.auth.JwtService
import calebxzau.craftrdi.server.master.http.AuthError
import calebxzau.craftrdi.server.master.http.RequestError
import calebxzau.craftrdi.server.master.mojang.MojangProfileClient
import calebxzau.craftrdi.shared.model.account.AccountClothDto
import calebxzau.craftrdi.shared.model.account.AccountDto
import calebxzau.craftrdi.shared.model.account.AccountLoginRequest
import calebxzau.craftrdi.shared.model.account.AccountLoginResponse
import calebxzau.craftrdi.shared.model.account.AccountProfileUpdateRequest
import calebxzau.craftrdi.shared.model.account.AccountPublicDto
import calebxzau.craftrdi.shared.model.account.AccountRegisterRequest
import calebxzau.craftrdi.shared.model.account.AccountResetPasswordByMsaRequest
import calebxzau.craftrdi.shared.model.account.AccountSkinRequest
import calebxzau.craftrdi.shared.model.account.MsaCredentialsDto
import com.mongodb.MongoWriteException
import org.bson.types.ObjectId

class AccountService(
    private val accounts: AccountRepository,
    private val authLogs: AuthLogRepository,
    private val mojangProfiles: MojangProfileClient,
    private val jwtService: JwtService,
    private val limiter: LoginFailureLimiter
) {
    suspend fun register(
        request: AccountRegisterRequest,
        context: LoginRequestContext
    ): AccountLoginResponse {
        request.validate()

        if (accounts.findByQq(request.qq) != null) throw RequestError("QQ被占用")
        if (accounts.findByName(request.name) != null) throw RequestError("昵称被占用")

        val verifiedMsa = request.msa?.let { mojangProfiles.verify(it) }

        val account = AccountDocument(
            name = request.name,
            qq = request.qq,
            pwd = request.pwd,
            msid = verifiedMsa?.uuid,
            cloth = verifiedMsa?.cloth ?: AccountClothDto()
        )

        try {
            accounts.insert(account)
        } catch (cause: MongoWriteException) {
            throw RequestError(cause.duplicateFieldMessage() ?: "账号已存在")
        }

        authLogs.insert(context.toAuthLog(account.id))
        return account.toLoginResponse()
    }

    suspend fun login(
        request: AccountLoginRequest,
        context: LoginRequestContext
    ): AccountLoginResponse {
        val account = accounts.findByLogin(request.usr)
            ?: throw AuthError("账号或密码错误")

        if (limiter.isBlocked(account.id)) {
            throw RequestError("登录尝试过于频繁，请稍后再试")
        }

        if (account.pwd != request.pwd) {
            limiter.recordFailure(account.id)
            throw AuthError("账号或密码错误")
        }

        limiter.clear(account.id)
        authLogs.insert(context.toAuthLog(account.id))
        return account.toLoginResponse()
    }

    suspend fun getAccount(id: ObjectId): AccountDto =
        accounts.findById(id)?.toDto()
            ?: throw AuthError("登录已失效，请重新登录")

    suspend fun changeSkin(accountId: ObjectId, request: AccountSkinRequest): AccountDto {
        request.validate()
        val account = requireAccount(accountId)
        accounts.updateCloth(
            id = account.id,
            cloth = AccountClothDto(
                isSlim = request.isSlim,
                skin = request.skin,
                cape = request.cape
            )
        )
        return requireAccount(account.id).toDto()
    }

    suspend fun updateProfile(accountId: ObjectId, request: AccountProfileUpdateRequest): AccountDto {
        val account = requireAccount(accountId)
        request.name?.let { validatePlayerName(it) }
        request.qq?.let { validateQq(it) }
        request.pwd?.let { validatePassword(it) }

        val newName = request.name?.takeUnless { it == account.name }
        val newQq = request.qq?.takeUnless { it == account.qq }
        val newPwd = request.pwd?.takeUnless { it == account.pwd }

        newName?.let {
            if (accounts.findByName(it) != null) throw RequestError("昵称被占用")
        }
        newQq?.let {
            if (accounts.findByQq(it) != null) throw RequestError("QQ被占用")
        }

        try {
            accounts.updateProfile(account.id, newName, newQq, newPwd)
        } catch (cause: MongoWriteException) {
            throw RequestError(cause.duplicateFieldMessage() ?: "账号已存在")
        }

        return requireAccount(account.id).toDto()
    }

    suspend fun bindMsa(accountId: ObjectId, msa: MsaCredentialsDto): AccountDto {
        val account = requireAccount(accountId)
        val verifiedMsa = mojangProfiles.verify(msa)
        accounts.updateMsa(
            id = account.id,
            msid = verifiedMsa.uuid,
            cloth = verifiedMsa.cloth
        )
        return requireAccount(account.id).toDto()
    }

    suspend fun resetPasswordByMsa(request: AccountResetPasswordByMsaRequest) {
        validateQq(request.qq)
        validatePassword(request.newPwd)

        val verifiedMsa = mojangProfiles.verify(request.msa)
        val account = accounts.findByQq(request.qq)
            ?: throw RequestError("无此账号")
        if (account.msid != verifiedMsa.uuid) {
            throw RequestError("此微软账号未绑定该账号")
        }

        accounts.updatePassword(account.id, request.newPwd)
    }

    fun parsePublicInfoQuery(ids: String?, names: String?): PublicInfoQuery {
        if (!ids.isNullOrBlank() && !names.isNullOrBlank()) {
            throw RequestError("ids和names不能同时提供")
        }

        ids?.takeIf { it.isNotBlank() }?.let {
            val parsedIds = splitBatchTokens(it).map { token ->
                if (!ObjectId.isValid(token)) throw RequestError("账号ID格式错误")
                ObjectId(token)
            }
            return PublicInfoQuery.Ids(parsedIds)
        }

        names?.takeIf { it.isNotBlank() }?.let {
            return PublicInfoQuery.Names(splitBatchTokens(it))
        }

        return PublicInfoQuery.Empty
    }

    suspend fun getPublicInfos(query: PublicInfoQuery): List<AccountPublicDto> =
        when (query) {
            PublicInfoQuery.Empty -> emptyList()
            is PublicInfoQuery.Ids -> {
                val byId = accounts.findByIds(query.ids).associateBy { it.id }
                query.ids.mapNotNull { byId[it]?.toPublicDto() }
            }
            is PublicInfoQuery.Names -> {
                val byName = accounts.findByNames(query.names).associateBy { it.name }
                query.names.mapNotNull { byName[it]?.toPublicDto() }
            }
        }

    private suspend fun requireAccount(id: ObjectId): AccountDocument =
        accounts.findById(id) ?: throw AuthError("登录已失效，请重新登录")

    private fun AccountDocument.toLoginResponse(): AccountLoginResponse =
        AccountLoginResponse(
            account = toDto(),
            token = jwtService.generateToken(id)
        )

    private fun AccountRegisterRequest.validate() {
        validatePlayerName(name)
        validateQq(qq)
        validatePassword(pwd)
    }

    private fun AccountSkinRequest.validate() {
        validateHttpUrl(skin, "皮肤链接格式错误")
        cape?.let { validateHttpUrl(it, "披风链接格式错误") }
    }
}

sealed interface PublicInfoQuery {
    data object Empty : PublicInfoQuery
    data class Ids(val ids: List<ObjectId>) : PublicInfoQuery
    data class Names(val names: List<String>) : PublicInfoQuery
}

data class LoginRequestContext(
    val ip: String,
    val userAgent: String?
) {
    fun toAuthLog(accountId: ObjectId): AuthLogDocument =
        AuthLogDocument(
            accountId = accountId,
            ip = ip,
            userAgent = userAgent
        )
}

fun AccountDocument.toDto(): AccountDto =
    AccountDto(
        id = id.toHexString(),
        name = name,
        qq = qq,
        msid = msid?.toString(),
        cloth = cloth
    )

fun AccountDocument.toPublicDto(): AccountPublicDto =
    AccountPublicDto(
        id = id.toHexString(),
        name = name,
        cloth = cloth
    )

private fun validatePlayerName(name: String) {
    if (!name.allPlayerNameCodePointsValid()) {
        throw RequestError("昵称只能包含字母数字汉字_")
    }
    val len = name.displayLength()
    if (len !in 3..24) {
        throw RequestError("昵称长度应在3~24，当前为${len}（一个汉字算两个）")
    }
}

private fun validateQq(qq: String) {
    if (qq.length !in 5..10 || !qq.all { it in '0'..'9' }) {
        throw RequestError("QQ号格式不正确")
    }
}

private fun validatePassword(pwd: String) {
    if (pwd.length !in 6..16) {
        throw RequestError("密码长度须在6~16个字符")
    }
}

private fun validateHttpUrl(url: String, message: String) {
    if (!url.startsWith("http://") && !url.startsWith("https://")) {
        throw RequestError(message)
    }
    if (url.substringAfter("://").isBlank()) {
        throw RequestError(message)
    }
}

private fun splitBatchTokens(raw: String): List<String> {
    val tokens = raw.split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    if (tokens.size > 100) {
        throw RequestError("一次最多查询100个账号")
    }
    return tokens
}

private fun String.allPlayerNameCodePointsValid(): Boolean {
    if (isEmpty()) return false
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        if (!codePoint.isPlayerNameCodePoint()) return false
        index += Character.charCount(codePoint)
    }
    return true
}

private fun Int.isPlayerNameCodePoint(): Boolean =
    this in 'a'.code..'z'.code ||
        this in 'A'.code..'Z'.code ||
        this in '0'.code..'9'.code ||
        this == '_'.code ||
        this in 0x4E00..0x9FFF ||
        this in 0x3400..0x4DBF ||
        this in 0x20000..0x2A6DF ||
        this in 0x2A700..0x2B73F ||
        this in 0x2B740..0x2B81F ||
        this in 0x2B820..0x2CEAF ||
        this in 0xF900..0xFAFF ||
        this in 0x2F800..0x2FA1F

private fun String.displayLength(): Int {
    var len = 0
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        len += if (codePoint.isWideCodePoint()) 2 else 1
        index += Character.charCount(codePoint)
    }
    return len
}

private fun Int.isWideCodePoint(): Boolean =
    this in 0x4E00..0x9FFF ||
        this in 0x3400..0x4DBF ||
        this in 0x20000..0x2A6DF ||
        this in 0x2A700..0x2B73F ||
        this in 0x2B740..0x2B81F ||
        this in 0x2B820..0x2CEAF ||
        this in 0xAC00..0xD7A3 ||
        this in 0x1100..0x11FF ||
        this in 0x3130..0x318F ||
        this in 0x3040..0x309F ||
        this in 0x30A0..0x30FF ||
        this in 0x31F0..0x31FF ||
        this in 0x1B000..0x1B0FF ||
        this in 0x3100..0x312F ||
        this in 0x31A0..0x31BF ||
        this in 0xFF01..0xFF60 ||
        this in 0xFFE0..0xFFE6 ||
        this in 0x3200..0x32FF ||
        this in 0x3300..0x33FF ||
        this in 0xF900..0xFAFF ||
        this in 0x2F800..0x2FA1F ||
        this in 0x1F300..0x1F64F ||
        this in 0x1F680..0x1F6FF ||
        this in 0x1F900..0x1F9FF ||
        this in 0x1FA70..0x1FAFF ||
        this in 0x2600..0x26FF ||
        this in 0x2700..0x27BF
