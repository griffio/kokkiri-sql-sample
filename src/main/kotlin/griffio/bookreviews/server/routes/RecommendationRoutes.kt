package griffio.bookreviews.server.routes

import griffio.bookreviews.server.UserSession
import griffio.bookreviews.server.toCurrentUser
import griffio.bookreviews.services.RecommendationService
import griffio.bookreviews.views.recommendationsContent
import griffio.bookreviews.views.respondPage
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.html.h1

fun Route.recommendationRoutes(recommendations: RecommendationService) {
    authenticate("session") {
        get("/recommendations") {
            val me = call.principal<UserSession>()?.toCurrentUser()
                ?: return@get call.respond(HttpStatusCode.Unauthorized)
            val recs = recommendations.forUser(me)
            call.respondPage(me, "For you") {
                h1 { +"Recommended for you" }
                recommendationsContent(recs)
            }
        }
    }
}
