package calebxzau.craftrdi.shared.model

import kotlinx.serialization.Serializable

@Serializable
data class Response<T>(
    val code: Int,
    val msg: String,
    val data: T? = null
) {
    val ok: Boolean
        get() = code == 0
}
