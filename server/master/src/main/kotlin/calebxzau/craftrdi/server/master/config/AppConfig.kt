package calebxzau.craftrdi.server.master.config

import kotlinx.serialization.Serializable

@Serializable
data class AppConfig(
    val database: DatabaseConfig = DatabaseConfig(),
    val jwt: JwtConfig = JwtConfig(),
    val storage: StorageConfig = StorageConfig()
)

@Serializable
data class DatabaseConfig(
    val url: String = "jdbc:postgresql://127.0.0.1:5432/craftrdi",
    val user: String = "craftrdi",
    val password: String = "craftrdi",
    val maximumPoolSize: Int = 10
)

@Serializable
data class StorageConfig(
    val dataDir: String = "data"
)

@Serializable
data class JwtConfig(
    val issuer: String = "craftrdi",
    val audience: String = "craftrdi-clients",
    val realm: String = "CraftRDI",
    val expiresInSeconds: Long = 7 * 24 * 3600
)
