package calebxzau.craftrdi.server.master.routes

import calebxzau.craftrdi.server.master.ServerInfo
import calebxzau.craftrdi.server.master.http.ok
import calebxzau.craftrdi.shared.model.system.HealthResponse
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

fun Route.healthRoutes() {
    get("/health") {
        call.ok(
            HealthResponse(
                status = "ok",
                service = ServerInfo.SERVICE_NAME,
                version = ServerInfo.VERSION
            )
        )
    }
}
