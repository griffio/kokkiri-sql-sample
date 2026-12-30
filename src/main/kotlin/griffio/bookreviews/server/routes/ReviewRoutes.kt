package griffio.bookreviews.server.routes

import griffio.bookreviews.db.context
import griffio.bookreviews.db.gen.BooksBookId
import griffio.bookreviews.records.CurrentUser
import griffio.bookreviews.records.Rating
import griffio.bookreviews.records.RatingSummary
import griffio.bookreviews.records.Review
import griffio.bookreviews.records.ReviewWithUser
import griffio.bookreviews.server.UserSession
import griffio.bookreviews.server.isHtmx
import griffio.bookreviews.server.toCurrentUser
import griffio.bookreviews.services.ReviewOutcome
import griffio.bookreviews.services.ReviewService
import griffio.bookreviews.validation.validate
import griffio.bookreviews.views.avgRatingBlock
import griffio.bookreviews.views.respondFragment
import griffio.bookreviews.views.reviewList
import griffio.bookreviews.views.reviewPanel
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route

fun Route.reviewRoutes(reviews: ReviewService) {
    authenticate("session") {
        route("/books/{id}/review") {
            put { call.submitReview(reviews) }
            post { call.submitReview(reviews) }
            delete { call.removeReview(reviews) }
            post("delete") { call.removeReview(reviews) }
        }
    }
}

private suspend fun ApplicationCall.submitReview(reviews: ReviewService) {
    val me = principal<UserSession>()?.toCurrentUser() ?: return respond(HttpStatusCode.Unauthorized)
    val bookId = parameters["id"]?.toLongOrNull()?.let(::BooksBookId) ?: return respond(HttpStatusCode.NotFound)
    val params = receiveParameters()
    val rating = Rating.parse(params["rating"])
    validate {
        rule(rating != null, "choose a rating from 1 to 5 stars (half points allowed)")
    }
    val body = params["body"]?.trim()?.takeUnless { it.isEmpty() }
    when (val outcome = reviews.submit(me, bookId, checkNotNull(rating), body)) {
        is ReviewOutcome.Saved -> respondAfterReview(me, bookId, outcome.review, outcome.summary, outcome.reviews)
        is ReviewOutcome.Removed -> respond(HttpStatusCode.NotFound)
        ReviewOutcome.BookNotFound -> respond(HttpStatusCode.NotFound)
    }
}

private suspend fun ApplicationCall.removeReview(reviews: ReviewService) {
    val me = principal<UserSession>()?.toCurrentUser() ?: return respond(HttpStatusCode.Unauthorized)
    val bookId = parameters["id"]?.toLongOrNull()?.let(::BooksBookId) ?: return respond(HttpStatusCode.NotFound)
    when (val outcome = reviews.remove(me, bookId)) {
        is ReviewOutcome.Removed -> respondAfterReview(me, bookId, null, outcome.summary, outcome.reviews)
        is ReviewOutcome.Saved -> respond(HttpStatusCode.NotFound)
        ReviewOutcome.BookNotFound -> respond(HttpStatusCode.NotFound)
    }
}

private suspend fun ApplicationCall.respondAfterReview(
    me: CurrentUser,
    bookId: BooksBookId,
    myReview: Review?,
    summary: RatingSummary,
    reviews: List<ReviewWithUser>,
) {
    if (isHtmx) {
        val viewer: CurrentUser? = me
        respondFragment {
            context(viewer) {
                reviewPanel(bookId, myReview)
            }
            avgRatingBlock(summary, oob = true)
            reviewList(reviews, oob = true)
        }
    } else {
        respondRedirect("/books/${bookId.value}")
    }
}
