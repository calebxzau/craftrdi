package calebxzau.craftrdi.server.master.plugins

import calebxzau.craftrdi.server.master.account.AccountService
import calebxzau.craftrdi.server.master.routes.accountRoutes
import calebxzau.craftrdi.server.master.routes.healthRoutes
import io.ktor.server.application.Application
import io.ktor.server.routing.routing

fun Application.configureRouting(accountService: AccountService) {
    routing {
        healthRoutes()
        accountRoutes(accountService)
    }
}
