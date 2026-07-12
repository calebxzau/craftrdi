package calebxzau.craftrdi.client.serverapi

sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>

    data class Failure(
        val kind: ApiFailureKind,
        val message: String,
        val code: Int? = null
    ) : ApiResult<Nothing>
}

enum class ApiFailureKind {
    SERVER,
    TIMEOUT,
    NETWORK,
    PROTOCOL,
    CONFIG
}
