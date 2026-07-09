package calebxzau.craftrdi.server.master.http

import calebxzau.craftrdi.shared.model.Response
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond

suspend inline fun <reified T> ApplicationCall.ok(data: T, msg: String = "") {
    respond(HttpStatusCode.OK, Response(code = 0, msg = msg, data = data))
}

suspend fun ApplicationCall.ok(msg: String = "ok") {
    respond(HttpStatusCode.OK, Response<Unit>(code = 0, msg = msg))
}

suspend fun ApplicationCall.err(code: Int, msg: String) {
    respond(HttpStatusCode.OK, Response<Unit>(code = code, msg = msg))
}
