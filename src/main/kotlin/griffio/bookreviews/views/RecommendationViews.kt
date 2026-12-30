package griffio.bookreviews.views

import griffio.bookreviews.services.Recommendations
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.div
import kotlinx.html.h3
import kotlinx.html.p
import kotlinx.html.span

/** "A, B" for a non-empty list of names, null for an empty one. */
private fun List<String?>.namesOrNull(): String? = filterNotNull().joinToString(", ").ifEmpty { null }

fun FlowContent.recommendationsContent(recommendations: Recommendations) {
    when (recommendations) {
        is Recommendations.Personal -> {
            p(classes = "lead") { +"Because of books you rated 4 stars or higher — matched by shared authors and genres." }
            div(classes = "grid") {
                for (item in recommendations.items) {
                    div(classes = "card") {
                        h3 { a(href = "/books/${item.bookId.value}") { +item.title } }
                        item.authorNames.namesOrNull()?.let { p(classes = "meta") { +it } }
                        div(classes = "rating-row") { starDisplay(item.avgRating) }
                        p(classes = "badges") {
                            if (item.sharedAuthors > 0) span(classes = "badge strong") {
                                +"${item.sharedAuthors} shared author${if (item.sharedAuthors == 1L) "" else "s"}"
                            }
                            if (item.sharedGenres > 0) span(classes = "badge") {
                                +"${item.sharedGenres} shared genre${if (item.sharedGenres == 1L) "" else "s"}"
                            }
                        }
                        item.genreNames.namesOrNull()?.let { p(classes = "meta") { +it } }
                    }
                }
            }
        }
        is Recommendations.Popular -> {
            p(classes = "lead") { +"Rate a few books 4 stars or higher to get personal recommendations. Meanwhile, popular with other readers:" }
            div(classes = "grid") {
                for (item in recommendations.items) {
                    div(classes = "card") {
                        h3 { a(href = "/books/${item.bookId.value}") { +item.title } }
                        item.authorNames.namesOrNull()?.let { p(classes = "meta") { +it } }
                        div(classes = "rating-row") { starDisplay(item.avgRating) }
                        p(classes = "meta") {
                            +listOfNotNull(
                                "${item.reviewCount} review${if (item.reviewCount == 1L) "" else "s"}",
                                item.genreNames.namesOrNull(),
                            ).joinToString(" · ")
                        }
                    }
                }
            }
        }
    }
}
