package calebxzau.craftrdi.client.config

import kotlinx.serialization.Serializable

@Serializable
data class AppConfig(
    val schemaVersion: Int = 1
)

