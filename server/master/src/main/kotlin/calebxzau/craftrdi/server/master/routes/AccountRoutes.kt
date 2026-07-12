package calebxzau.craftrdi.server.master.routes

import calebxzau.craftrdi.server.master.account.AccountService
import calebxzau.craftrdi.server.master.account.LoginRequestContext
import calebxzau.craftrdi.server.master.http.AuthError
import calebxzau.craftrdi.server.master.http.RequestError
import calebxzau.craftrdi.server.master.http.ok
import calebxzau.craftrdi.shared.model.account.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.plugins.*
import io.ktor.server.request.*
import io.ktor.server.routing.*
import java.util.UUID

fun Route.accountRoutes(accountService: AccountService) {
    route("/account") {
        post("/register") {
            val request = call.receiveJson<AccountRegisterRequest>()
            call.ok(accountService.register(request, call.loginContext()))
        }

        post("/login") {
            val request = call.receiveJson<AccountLoginRequest>()
            call.ok(accountService.login(request, call.loginContext()))
        }

        post("/reset-pwd/msa") {
            val request = call.receiveJson<AccountResetPasswordByMsaRequest>()
            accountService.resetPasswordByMsa(request)
            call.ok()
        }

        get("/infos") {
            val query = accountService.parsePublicInfoQuery(
                ids = call.request.queryParameters["ids"],
                names = call.request.queryParameters["names"]
            )
            call.ok(accountService.getPublicInfos(query))
        }

        authenticate("auth-jwt") {
            get("/me") {
                call.ok(accountService.getAccount(call.accountId()))
            }

            post("/skin") {
                val request = call.receiveJson<AccountSkinRequest>()
                call.ok(accountService.changeSkin(call.accountId(), request))
            }

            put("/profile") {
                val request = call.receiveJson<AccountProfileUpdateRequest>()
                call.ok(accountService.updateProfile(call.accountId(), request))
            }

            post("/bind-msa") {
                val request = call.receiveJson<MsaCredentialsDto>()
                call.ok(accountService.bindMsa(call.accountId(), request))
            }

            delete("/me") {
                val request = call.receiveJson<AccountDeleteRequest>()
                accountService.deleteAccount(call.accountId(), request)
                call.ok()
            }
        }
    }
}

private suspend inline fun <reified T : Any> ApplicationCall.receiveJson(): T {
    if (!request.contentType().match(ContentType.Application.Json)) {
        throw RequestError("json")
    }
    return runCatching { receive<T>() }
        .getOrElse { throw RequestError("请求内容格式错误") }
}

private fun ApplicationCall.loginContext(): LoginRequestContext =
    LoginRequestContext(
        ip = request.origin.remoteAddress,
        userAgent = request.headers[HttpHeaders.UserAgent]
    )

private fun ApplicationCall.accountId(): UUID {
    val uid = principal<JWTPrincipal>()
        ?.payload
        ?.getClaim("uid")
        ?.asString()
    return uid
        ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        ?: throw AuthError("登录已失效，请重新登录")
}
