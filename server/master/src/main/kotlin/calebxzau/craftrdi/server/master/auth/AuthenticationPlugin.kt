package calebxzau.craftrdi.server.master.auth

import calebxzau.craftrdi.server.master.config.JwtConfig
import calebxzau.craftrdi.server.master.http.err
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt

fun Application.configureAuthentication(
    jwtConfig: JwtConfig,
    jwtService: JwtService
) {
    install(Authentication) {
        jwt("auth-jwt") {
            realm = jwtConfig.realm
            verifier(jwtService.verifier)
            validate { credential ->
                val uid = credential.payload.getClaim("uid").asString()
                if (!uid.isNullOrBlank()) JWTPrincipal(credential.payload) else null
            }
            challenge { _, _ ->
                call.err(-401, "登录已失效，请重新登录")
            }
        }
    }
}
