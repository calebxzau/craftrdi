package calebxzau.craftrdi.shared.model.system

import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(
    val status: String,
    val service: String,
    val version: String
)
