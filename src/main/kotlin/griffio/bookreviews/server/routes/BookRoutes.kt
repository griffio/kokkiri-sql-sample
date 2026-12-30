package griffio.bookreviews.server.routes

import griffio.bookreviews.db.context
import griffio.bookreviews.db.gen.AuthorsAuthorId
import griffio.bookreviews.db.gen.BooksBookId
import griffio.bookreviews.db.gen.GenresGenreId
import griffio.bookreviews.records.BookSort
import griffio.bookreviews.server.currentUser
import griffio.bookreviews.services.BookService
import griffio.bookreviews.services.CatalogQuery
import griffio.bookreviews.views.bookDetailContent
import griffio.bookreviews.views.bookGrid
import griffio.bookreviews.views.filterBar
import griffio.bookreviews.views.respondFragment
import griffio.bookreviews.views.respondPage
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.html.a
import kotlinx.html.h1
import kotlinx.html.p

fun Route.bookRoutes(books: BookService) {
    get("/") {
        val me = call.currentUser
        val catalog = books.browse(call.request.queryParameters.catalogQuery())
        call.respondPage(me, "Books") {
            h1 { +"Books" }
            filterBar(catalog.filters, catalog.page.query)
            consumer.bookGrid(catalog.page)
        }
    }
    get("/fragments/books") {
        val page = books.catalog(call.request.queryParameters.catalogQuery())
        call.respondFragment { bookGrid(page) }
    }
    get("/books/{id}") {
        val me = call.currentUser
        val bookId = call.parameters["id"]?.toLongOrNull()?.let(::BooksBookId)
        val detail = bookId?.let { books.detail(it, me) }
        if (detail == null) {
            call.respondPage(me, "Not found", HttpStatusCode.NotFound) {
                h1 { +"Book not found" }
                p { a(href = "/") { +"Back to books" } }
            }
        } else {
            call.respondPage(me, detail.book.title) {
                context(me) {
                    bookDetailContent(detail)
                }
            }
        }
    }
}

private fun Parameters.catalogQuery(): CatalogQuery = CatalogQuery.of(
    genreId = this["genre"]?.toLongOrNull()?.let(::GenresGenreId),
    authorId = this["author"]?.toLongOrNull()?.let(::AuthorsAuthorId),
    search = this["q"],
    sort = BookSort.from(this["sort"]),
    page = this["page"]?.toIntOrNull(),
)
