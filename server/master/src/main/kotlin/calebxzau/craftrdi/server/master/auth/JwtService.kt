package calebxzau.craftrdi.server.master.auth

import calebxzau.craftrdi.server.master.config.JwtConfig
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.interfaces.JWTVerifier
import org.bson.types.ObjectId
import java.util.Date

class JwtService(
    private val config: JwtConfig
) {
    private val algorithm = Algorithm.HMAC256("craftrdi")

    val verifier: JWTVerifier by lazy {
        val builder = JWT.require(algorithm)
            .withIssuer(config.issuer)

        if (config.audience.isNotBlank()) {
            builder.withAudience(config.audience)
        }

        builder.build()
    }

    fun generateToken(accountId: ObjectId): String {
        val now = System.currentTimeMillis()
        val builder = JWT.create()
            .withIssuer(config.issuer)
            .withClaim("uid", accountId.toHexString())
            .withIssuedAt(Date(now))

        if (config.audience.isNotBlank()) {
            builder.withAudience(config.audience)
        }

        config.expiresInSeconds
            .takeIf { it > 0 }
            ?.let { builder.withExpiresAt(Date(now + it * 1000)) }

        return builder.sign(algorithm)
    }
}
