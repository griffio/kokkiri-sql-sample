package griffio.bookreviews.views

import griffio.bookreviews.db.gen.BooksBookId
import griffio.bookreviews.records.CurrentUser
import griffio.bookreviews.records.Rating
import griffio.bookreviews.records.RatingSummary
import griffio.bookreviews.records.Review
import griffio.bookreviews.records.ReviewWithUser
import java.util.Locale
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.TagConsumer
import kotlinx.html.a
import kotlinx.html.article
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.h3
import kotlinx.html.header
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.style
import kotlinx.html.textArea
import kotlinx.html.time
import kotlinx.html.title

/** Read-only star display with fractional fill for averages. */
fun FlowContent.starDisplay(rating: Double?) {
    val percent = ((rating ?: 0.0) / 5.0 * 100).toInt()
    span(classes = "stars") {
        // Locale.ROOT: a German-locale JVM would otherwise render "4,5".
        attributes["aria-label"] = rating?.let { "%.1f out of 5".format(Locale.ROOT, it) } ?: "not yet rated"
        +"★★★★★"
        span(classes = "fill") {
            style = "width:$percent%"
            +"★★★★★"
        }
    }
    span(classes = "avg-num") { +(rating?.let { "%.1f".format(Locale.ROOT, it) } ?: "–") }
}

/** Half-point star picker: radio inputs 1.0..5.0 in 0.5 steps, styled by CSS alone. */
fun FlowContent.starInput(current: Rating?) {
    div(classes = "star-input") {
        var value = 5.0
        while (value >= 1.0) {
            val inputId = "star-${(value * 10).toInt()}"
            val star = Rating(value)
            input(type = InputType.radio, name = "rating") {
                id = inputId
                this.value = star.value.toString()
                checked = current?.value == star.value
                required = true
            }
            // 0.5 is not a valid rating, so star 1 has no left half: render it whole.
            label(classes = when {
                value == 1.0 -> "full"
                value % 1.0 == 0.0 -> "half-r"
                else -> "half-l"
            }) {
                htmlFor = inputId
                title = "${star.display()} star${if (value == 1.0) "" else "s"}"
                +"★"
            }
            value -= 0.5
        }
    }
}

fun TagConsumer<*>.avgRatingBlock(summary: RatingSummary, oob: Boolean = false) {
    div(classes = "avg-rating") {
        id = "avg-rating"
        if (oob) attributes["hx-swap-oob"] = "true"
        starDisplay(summary.avgRating)
        span(classes = "meta") { +"${summary.reviewCount} review${if (summary.reviewCount == 1L) "" else "s"}" }
    }
}

context(me: CurrentUser?)
fun TagConsumer<*>.reviewPanel(bookId: BooksBookId, myReview: Review?) {
    div(classes = "my-review") {
        id = "my-review"
        if (me == null) {
            p { a(href = "/login") { +"Log in" }; +" to rate and review this book." }
        } else {
            h3 { +(if (myReview == null) "Add your review" else "Your review") }
            reviewForm(bookId, myReview)
        }
    }
}

fun FlowContent.reviewForm(bookId: BooksBookId, existing: Review?) {
    form(action = "/books/${bookId.value}/review", method = FormMethod.post, classes = "review-form") {
        attributes["hx-put"] = "/books/${bookId.value}/review"
        attributes["hx-target"] = "#my-review"
        attributes["hx-swap"] = "outerHTML"
        div(classes = "error-slot") { id = "form-errors" }
        starInput(existing?.rating)
        textArea(classes = "review-body") {
            name = "body"
            placeholder = "Your review (optional)"
            +(existing?.body ?: "")
        }
        button(type = ButtonType.submit) { +(if (existing == null) "Post review" else "Update review") }
    }
    if (existing != null) {
        form(action = "/books/${bookId.value}/review/delete", method = FormMethod.post, classes = "inline") {
            attributes["hx-delete"] = "/books/${bookId.value}/review"
            attributes["hx-confirm"] = "Delete your review?"
            attributes["hx-target"] = "#my-review"
            attributes["hx-swap"] = "outerHTML"
            button(type = ButtonType.submit, classes = "linklike danger") { +"Delete my review" }
        }
    }
}

fun TagConsumer<*>.reviewList(reviews: List<ReviewWithUser>, oob: Boolean = false) {
    div(classes = "review-list") {
        id = "review-list"
        if (oob) attributes["hx-swap-oob"] = "true"
        if (reviews.isEmpty()) {
            p(classes = "empty") { +"No reviews yet — be the first." }
        }
        for (review in reviews) {
            article(classes = "review") {
                header {
                    strong { +review.username }
                    starDisplay(review.rating.value)
                    time { +review.createdAt.toLocalDate().toString() }
                }
                review.body?.let { p { +it } }
            }
        }
    }
}
