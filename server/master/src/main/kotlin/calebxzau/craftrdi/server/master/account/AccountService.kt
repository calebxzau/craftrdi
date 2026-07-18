package calebxzau.craftrdi.server.master.account

import calebxzau.craftrdi.server.master.auth.JwtService
import calebxzau.craftrdi.server.master.http.AuthError
import calebxzau.craftrdi.server.master.http.RequestError
import calebxzau.craftrdi.server.master.infra.postgres.DatabaseProvider
import calebxzau.craftrdi.server.master.mojang.MojangProfileClient
import calebxzau.craftrdi.shared.model.account.*
import calebxzau.craftrdi.shared.model.system.HwSpec
import java.util.UUID

class AccountService(
    private val database: DatabaseProvider,
    private val accounts: AccountRepository,
    private val authLogs: AuthLogRepository,
    private val mojangProfiles: MojangProfileClient,
    private val jwtService: JwtService,
    private val limiter: PasswordFailureLimiter
) {
    suspend fun register(
        request: AccountRegisterRequest,
        context: LoginRequestContext
    ): AccountLoginResponse {
        request.validate()
        database.transaction {
            ensureNameAndQqAvailable(request.name, request.qq)
        }

        val verifiedMsa = request.msa?.let { mojangProfiles.verify(it) }
        val account = translateAccountConflict {
            database.transaction {
                ensureNameAndQqAvailable(request.name, request.qq)
                val inserted = accounts.insert(
                    NewAccount(
                        name = request.name,
                        qq = request.qq,
                        pwd = request.pwd,
                        msid = verifiedMsa?.uuid,
                        cloth = verifiedMsa?.cloth ?: AccountClothDto()
                    )
                )
                authLogs.insert(context.toAuthLog(inserted.id, request.hwSpec))
                inserted
            }
        }
        return account.toLoginResponse()
    }

    suspend fun login(
        request: AccountLoginRequest,
        context: LoginRequestContext
    ): AccountLoginResponse {
        val account = database.transaction {
            val current = accounts.findByLogin(request.usr)
                ?: throw AuthError("账号或密码错误")

            if (limiter.isBlocked(current.id)) {
                throw RequestError("登录尝试过于频繁，请稍后再试")
            }
            if (current.pwd != request.pwd) {
                limiter.recordFailure(current.id)
                throw AuthError("账号或密码错误")
            }

            authLogs.insert(context.toAuthLog(current.id, request.hwSpec))
            current
        }
        limiter.clear(account.id)
        return account.toLoginResponse()
    }

    suspend fun getAccount(id: UUID): AccountDto =
        database.transaction { requireAccount(id).toDto() }

    suspend fun changeSkin(accountId: UUID, request: AccountSkinRequest): AccountDto {
        request.validate()
        return database.transaction {
            val account = requireAccount(accountId)
            accounts.updateCloth(
                id = account.id,
                cloth = AccountClothDto(
                    isSlim = request.isSlim,
                    skin = request.skin,
                    cape = request.cape
                )
            )
            requireAccount(account.id).toDto()
        }
    }

    suspend fun updateProfile(accountId: UUID, request: AccountProfileUpdateRequest): AccountDto {
        request.name?.let(::validatePlayerName)
        request.qq?.let(::validateQq)
        request.pwd?.let(::validatePassword)

        return translateAccountConflict {
            database.transaction {
                val account = requireAccount(accountId)
                val newName = request.name?.takeUnless { it == account.name }
                val newQq = request.qq?.takeUnless { it == account.qq }
                val newPwd = request.pwd?.takeUnless { it == account.pwd }

                newName?.let {
                    if (accounts.findByName(it) != null) throw RequestError("昵称被占用")
                }
                newQq?.let {
                    if (accounts.findByQq(it) != null) throw RequestError("QQ被占用")
                }

                accounts.updateProfile(account.id, newName, newQq, newPwd)
                requireAccount(account.id).toDto()
            }
        }
    }

    suspend fun bindMsa(accountId: UUID, msa: MsaCredentialsDto): AccountDto {
        database.transaction { requireAccount(accountId) }
        val verifiedMsa = mojangProfiles.verify(msa)

        return translateAccountConflict {
            database.transaction {
                val account = requireAccount(accountId)
                accounts.updateMsa(
                    id = account.id,
                    msid = verifiedMsa.uuid,
                    cloth = verifiedMsa.cloth
                )
                requireAccount(account.id).toDto()
            }
        }
    }

    suspend fun resetPasswordByMsa(request: AccountResetPasswordByMsaRequest) {
        validateQq(request.qq)
        validatePassword(request.newPwd)
        val verifiedMsa = mojangProfiles.verify(request.msa)

        database.transaction {
            val account = accounts.findByQqForUpdate(request.qq)
                ?: throw RequestError("无此账号")
            if (account.msid != verifiedMsa.uuid) {
                throw RequestError("此微软账号未绑定该账号")
            }
            accounts.updatePassword(account.id, request.newPwd)
        }
    }

    suspend fun deleteAccount(accountId: UUID, request: AccountDeleteRequest) {
        database.transaction {
            val account = accounts.findByIdForUpdate(accountId)
                ?: throw AuthError("登录已失效，请重新登录")
            if (limiter.isBlocked(account.id)) {
                throw RequestError("密码验证尝试过于频繁，请稍后再试")
            }
            if (account.pwd != request.pwd) {
                limiter.recordFailure(account.id)
                throw AuthError("密码错误")
            }
            if (!accounts.delete(account.id)) {
                throw AuthError("登录已失效，请重新登录")
            }
        }
        limiter.clear(accountId)
    }

    fun parsePublicInfoQuery(ids: String?, names: String?): PublicInfoQuery {
        if (!ids.isNullOrBlank() && !names.isNullOrBlank()) {
            throw RequestError("ids和names不能同时提供")
        }

        ids?.takeIf { it.isNotBlank() }?.let {
            val parsedIds = splitBatchTokens(it).map { token ->
                runCatching { UUID.fromString(token) }
                    .getOrElse { throw RequestError("账号ID格式错误") }
            }
            return PublicInfoQuery.Ids(parsedIds)
        }

        names?.takeIf { it.isNotBlank() }?.let {
            return PublicInfoQuery.Names(splitBatchTokens(it))
        }

        return PublicInfoQuery.Empty
    }

    suspend fun getPublicInfos(query: PublicInfoQuery): List<AccountPublicDto> =
        database.transaction {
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
        }

    private fun ensureNameAndQqAvailable(name: String, qq: String) {
        if (accounts.findByQq(qq) != null) throw RequestError("QQ被占用")
        if (accounts.findByName(name) != null) throw RequestError("昵称被占用")
    }

    private fun requireAccount(id: UUID): AccountRecord =
        accounts.findById(id) ?: throw AuthError("登录已失效，请重新登录")

    private fun AccountRecord.toLoginResponse(): AccountLoginResponse =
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
    data class Ids(val ids: List<UUID>) : PublicInfoQuery
    data class Names(val names: List<String>) : PublicInfoQuery
}

data class LoginRequestContext(
    val ip: String
) {
    fun toAuthLog(accountId: UUID, hwSpec: HwSpec?): AuthLogRecord =
        AuthLogRecord(
            accountId = accountId,
            ip = ip,
            hwSpec = hwSpec
        )
}

fun AccountRecord.toDto(): AccountDto =
    AccountDto(
        id = id.toString(),
        name = name,
        qq = qq,
        msid = msid?.toString(),
        cloth = cloth
    )

fun AccountRecord.toPublicDto(): AccountPublicDto =
    AccountPublicDto(
        id = id.toString(),
        name = name,
        cloth = cloth
    )

private suspend inline fun <T> translateAccountConflict(crossinline block: suspend () -> T): T =
    try {
        block()
    } catch (cause: AccountUniqueViolation) {
        throw when (cause.field) {
            AccountUniqueField.NAME -> RequestError("昵称被占用")
            AccountUniqueField.QQ -> RequestError("QQ被占用")
            AccountUniqueField.MSID -> RequestError("此微软账号已绑定其他账号")
        }
    }

private fun validatePlayerName(name: String) {
    playerNameValidationError(name)?.let { throw RequestError(it) }
}

private fun validateQq(qq: String) {
    qqValidationError(qq)?.let { throw RequestError(it) }
}

private fun validatePassword(pwd: String) {
    passwordValidationError(pwd)?.let { throw RequestError(it) }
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
