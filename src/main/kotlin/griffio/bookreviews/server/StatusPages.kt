package griffio.bookreviews.server

import griffio.bookreviews.validation.ValidationException
import griffio.bookreviews.views.errorList
import griffio.bookreviews.views.respondFragment
import griffio.bookreviews.views.respondPage
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respondText
import kotlinx.html.a
import kotlinx.html.h1
import kotlinx.html.p

fun Application.configureStatusPages() {
    install(StatusPages) {
        exception<ValidationException> { call, cause ->
            if (call.isHtmx) {
                call.response.headers.append("HX-Retarget", "#form-errors")
                call.response.headers.append("HX-Reswap", "innerHTML")
                call.respondFragment(HttpStatusCode.BadRequest) { errorList(cause.errors) }
            } else {
                call.respondPage(call.currentUser, "Invalid input", HttpStatusCode.BadRequest) {
                    h1 { +"That didn't work" }
                    consumer.errorList(cause.errors)
                    p { a(href = "/") { +"Back to books" } }
                }
            }
        }
        exception<Throwable> { call, cause ->
            call.application.log.error("Unhandled error", cause)
            call.respondText("Something went wrong.", status = HttpStatusCode.InternalServerError)
        }
    }
}
