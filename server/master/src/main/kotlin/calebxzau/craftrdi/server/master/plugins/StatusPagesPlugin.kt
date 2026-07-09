package calebxzau.craftrdi.server.master.plugins

import calebxzau.craftrdi.server.master.http.ApiError
import calebxzau.craftrdi.server.master.http.err
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.plugins.statuspages.*

fun Application.configureStatusPages() {
    val log = environment.log
    install(StatusPages) {
        exception<ApiError> { call, cause ->
            call.err(cause.code, cause.message)
        }
        exception<Throwable> { call, cause ->
            log.error("Unhandled server error", cause)
            call.err(-500, "内部错误")
        }
        status(HttpStatusCode.NotFound) { call, _ ->
            call.err(-404, "找不到")
        }
        status(HttpStatusCode.BadRequest) { call, _ ->
            call.err(-1, "格式错误")
        }
        status(HttpStatusCode.UnsupportedMediaType) { call, _ ->
            call.err(-1, "仅接受json")
        }
        status(HttpStatusCode.MethodNotAllowed) { call, _ ->
            call.err(-1, "方法错")
        }
    }
}
