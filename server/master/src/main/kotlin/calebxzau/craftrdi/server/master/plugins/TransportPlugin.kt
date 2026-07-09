package calebxzau.craftrdi.server.master.plugins

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.sse.SSE
import io.ktor.server.websocket.WebSockets

fun Application.configureTransport() {
    install(WebSockets)
    install(SSE)
}
