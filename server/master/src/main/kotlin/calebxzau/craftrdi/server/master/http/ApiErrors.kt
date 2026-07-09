package calebxzau.craftrdi.server.master.http

open class ApiError(
    val code: Int,
    override val message: String
) : RuntimeException(message)

class RequestError(message: String) : ApiError(-1, message)

class AuthError(message: String) : ApiError(-401, message)
