package griffio.bookreviews.server.routes

import griffio.bookreviews.server.UserSession
import griffio.bookreviews.server.currentUser
import griffio.bookreviews.server.isHtmx
import griffio.bookreviews.services.AuthService
import griffio.bookreviews.services.RegisterOutcome
import griffio.bookreviews.views.authCard
import griffio.bookreviews.views.errorList
import griffio.bookreviews.views.respondFragment
import griffio.bookreviews.views.respondPage
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.sessions.clear
import io.ktor.server.sessions.sessions
import io.ktor.server.sessions.set

fun Route.authRoutes(auth: AuthService) {
    get("/login") {
        call.respondPage(call.currentUser, "Log in") { authCard(register = false) }
    }
    get("/register") {
        call.respondPage(call.currentUser, "Create account") { authCard(register = true) }
    }
    post("/login") {
        val params = call.receiveParameters()
        val user = auth.login(params["username"].orEmpty().trim(), params["password"].orEmpty())
        if (user == null) {
            call.respondFormErrors(HttpStatusCode.Unauthorized, listOf("Wrong username or password"), register = false)
        } else {
            call.sessions.set(UserSession.issue(user.id, user.username))
            call.redirectHome()
        }
    }
    post("/register") {
        val params = call.receiveParameters()
        val username = params["username"].orEmpty().trim()
        when (val outcome = auth.register(username, params["email"].orEmpty().trim(), params["password"].orEmpty())) {
            is RegisterOutcome.Created -> {
                call.sessions.set(UserSession.issue(outcome.user.id, outcome.user.username))
                call.redirectHome()
            }
            RegisterOutcome.UsernameTaken ->
                call.respondFormErrors(HttpStatusCode.BadRequest, listOf("That username is taken"), register = true)
            RegisterOutcome.EmailTaken ->
                call.respondFormErrors(HttpStatusCode.BadRequest, listOf("That email is already registered"), register = true)
        }
    }
    post("/logout") {
        call.sessions.clear<UserSession>()
        call.redirectHome()
    }
}

private suspend fun ApplicationCall.redirectHome() {
    if (isHtmx) {
        response.headers.append("HX-Redirect", "/")
        respond(HttpStatusCode.OK)
    } else {
        respondRedirect("/")
    }
}

private suspend fun ApplicationCall.respondFormErrors(status: HttpStatusCode, errors: List<String>, register: Boolean) {
    if (isHtmx) {
        respondFragment(status) { errorList(errors) }
    } else {
        respondPage(null, if (register) "Create account" else "Log in", status) { authCard(register, errors) }
    }
}
