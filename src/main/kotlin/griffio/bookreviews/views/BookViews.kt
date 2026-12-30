package griffio.bookreviews.views

import griffio.bookreviews.records.BookSort
import griffio.bookreviews.records.BookSummary
import griffio.bookreviews.records.CurrentUser
import griffio.bookreviews.services.BookDetail
import griffio.bookreviews.services.CatalogFilters
import griffio.bookreviews.services.CatalogPage
import griffio.bookreviews.services.CatalogQuery
import io.ktor.http.formUrlEncode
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
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.nav
import kotlinx.html.noScript
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.select
import kotlinx.html.span

/** The query string that reproduces [this] catalogue view, defaults left out. */
fun CatalogQuery.toQueryString(): String = listOfNotNull(
    genreId?.let { "genre" to it.value.toString() },
    authorId?.let { "author" to it.value.toString() },
    search?.let { "q" to it },
    sort.takeUnless { it == BookSort.TITLE }?.let { "sort" to it.name.lowercase() },
    page.takeIf { it > 1 }?.let { "page" to it.toString() },
).formUrlEncode()

fun FlowContent.filterBar(filters: CatalogFilters, query: CatalogQuery) {
    val genreId = query.genreId
    val authorId = query.authorId
    val sort = query.sort
    form(action = "/", method = FormMethod.get, classes = "filters") {
        attributes["hx-get"] = "/fragments/books"
        attributes["hx-target"] = "#book-grid"
        attributes["hx-swap"] = "outerHTML"
        // A select fires `input` on change, so one debounced trigger covers
        // typing in the search box and picking a filter alike. Changing any
        // filter starts again from page 1, since the form carries no page.
        attributes["hx-trigger"] = "input delay:300ms"
        label(classes = "search") {
            +"Search"
            input(type = InputType.search, name = "q") {
                value = query.search.orEmpty()
                placeholder = "Title, description or author"
                maxLength = CatalogQuery.MAX_SEARCH_LENGTH.toString()
            }
        }
        label {
            +"Genre"
            select {
                name = "genre"
                option {
                    value = ""
                    +"All genres"
                }
                for (genre in filters.genres) option {
                    value = genre.id.value.toString()
                    selected = genre.id == genreId
                    +genre.name
                }
            }
        }
        label {
            +"Author"
            select {
                name = "author"
                option {
                    value = ""
                    +"All authors"
                }
                for (author in filters.authors) option {
                    value = author.id.value.toString()
                    selected = author.id == authorId
                    +author.name
                }
            }
        }
        label {
            +"Sort by"
            select {
                name = "sort"
                for (entry in BookSort.entries) option {
                    value = entry.name.lowercase()
                    selected = entry == sort
                    +entry.name.lowercase().replaceFirstChar(Char::uppercase)
                }
            }
        }
        noScript {
            button(type = ButtonType.submit) { +"Apply" }
        }
    }
}

/** One page of books plus its pager: the unit the filter form and the pager links swap. */
fun TagConsumer<*>.bookGrid(page: CatalogPage) {
    div {
        id = "book-grid"
        div(classes = "grid") {
            if (page.books.isEmpty()) p(classes = "empty") { +"No books match those filters." }
            for (book in page.books) bookCard(book)
        }
        val current = page.query.page
        if (current > 1 || page.hasNext) {
            nav(classes = "pager") {
                if (current > 1) pageLink(page.query.copy(page = current - 1), "← Previous")
                span(classes = "meta") { +"Page $current" }
                if (page.hasNext) pageLink(page.query.copy(page = current + 1), "Next →")
            }
        }
    }
}

private fun FlowContent.pageLink(target: CatalogQuery, text: String) {
    val query = target.toQueryString()
    a(href = "/?$query") {
        attributes["hx-get"] = "/fragments/books?$query"
        attributes["hx-target"] = "#book-grid"
        attributes["hx-swap"] = "outerHTML"
        // The address bar follows the page, so reload and back both work.
        attributes["hx-push-url"] = "/?$query"
        +text
    }
}

fun FlowContent.bookCard(book: BookSummary) {
    div(classes = "card") {
        h3 { a(href = "/books/${book.bookId.value}") { +book.title } }
        p(classes = "meta") {
            val authors = book.authorNames.filterNotNull().joinToString(", ").ifEmpty { null }
            +listOfNotNull(authors, book.publishedYear?.toString()).joinToString(" · ")
        }
        div(classes = "rating-row") { starDisplay(book.avgRating) }
        p(classes = "meta") { +"${book.reviewCount} review${if (book.reviewCount == 1L) "" else "s"}" }
        p(classes = "badges") {
            for (genre in book.genreNames.filterNotNull()) span(classes = "badge") { +genre }
        }
    }
}

context(me: CurrentUser?)
fun FlowContent.bookDetailContent(detail: BookDetail) {
    article(classes = "book-detail") {
        h1 { +detail.book.title }
        p(classes = "meta") {
            +detail.authors.joinToString(", ") { it.name }
            detail.book.publishedYear?.let { +" · $it" }
        }
        p(classes = "badges") {
            for (genre in detail.genres) span(classes = "badge") { +genre.name }
        }
        consumer.avgRatingBlock(detail.summary)
        detail.book.description?.let { p(classes = "description") { +it } }
        h2 { +"Reviews" }
        consumer.reviewPanel(detail.book.id, detail.myReview)
        consumer.reviewList(detail.reviews)
    }
}
