package griffio.bookreviews.services

import griffio.bookreviews.db.Db
import griffio.bookreviews.db.gen.AuthorsAuthorId
import griffio.bookreviews.db.gen.BooksBookId
import griffio.bookreviews.db.gen.GenresGenreId
import griffio.bookreviews.records.Author
import griffio.bookreviews.records.Book
import griffio.bookreviews.records.BookSort
import griffio.bookreviews.records.BookSummary
import griffio.bookreviews.records.CurrentUser
import griffio.bookreviews.records.Genre
import griffio.bookreviews.records.RatingSummary
import griffio.bookreviews.records.Review
import griffio.bookreviews.records.ReviewWithUser
import griffio.bookreviews.records.all
import griffio.bookreviews.records.authors
import griffio.bookreviews.records.byId
import griffio.bookreviews.records.find
import griffio.bookreviews.records.forBook
import griffio.bookreviews.records.genres
import griffio.bookreviews.records.ratingSummary
import griffio.bookreviews.records.summaries
import java.sql.Connection

/** What the reader asked the catalogue for. Blank search and pages below 1 are normalised away. */
data class CatalogQuery(
    val genreId: GenresGenreId? = null,
    val authorId: AuthorsAuthorId? = null,
    val search: String? = null,
    val sort: BookSort = BookSort.TITLE,
    val page: Int = 1,
) {
    init {
        require(page >= 1) { "page starts at 1" }
    }

    companion object {
        const val PAGE_SIZE = 24
        const val MAX_SEARCH_LENGTH = 200

        fun of(genreId: GenresGenreId?, authorId: AuthorsAuthorId?, search: String?, sort: BookSort, page: Int?): CatalogQuery =
            CatalogQuery(
                genreId = genreId,
                authorId = authorId,
                search = search?.trim()?.take(MAX_SEARCH_LENGTH)?.takeUnless { it.isEmpty() },
                sort = sort,
                page = page?.coerceAtLeast(1) ?: 1,
            )
    }
}

data class CatalogPage(val query: CatalogQuery, val books: List<BookSummary>, val hasNext: Boolean)

data class CatalogFilters(val genres: List<Genre>, val authors: List<Author>)

data class Catalog(val filters: CatalogFilters, val page: CatalogPage)

data class BookDetail(
    val book: Book,
    val authors: List<Author>,
    val genres: List<Genre>,
    val summary: RatingSummary,
    val reviews: List<ReviewWithUser>,
    val myReview: Review?,
)

class BookService(private val db: Db) {

    /** The whole catalogue page — filter options and one page of books — in one transaction. */
    suspend fun browse(query: CatalogQuery): Catalog = db.transaction {
        Catalog(CatalogFilters(Genre.all(), Author.all()), page(query))
    }

    /** One page of books, for the HTMX grid refresh. */
    suspend fun catalog(query: CatalogQuery): CatalogPage = db.transaction { page(query) }

    suspend fun detail(bookId: BooksBookId, me: CurrentUser?): BookDetail? = db.transaction {
        val book = Book.byId(bookId) ?: return@transaction null
        BookDetail(
            book = book,
            authors = book.authors(),
            genres = book.genres(),
            summary = book.ratingSummary(),
            reviews = Review.forBook(bookId),
            myReview = me?.let { Review.find(bookId, it.userId) },
        )
    }

    // One row past the page answers "is there a next page?" without a count.
    context(connection: Connection)
    private fun page(query: CatalogQuery): CatalogPage {
        val rows = Book.summaries(
            genreId = query.genreId,
            authorId = query.authorId,
            search = query.search,
            sort = query.sort,
            limit = CatalogQuery.PAGE_SIZE + 1L,
            offset = (query.page - 1L) * CatalogQuery.PAGE_SIZE,
        )
        return CatalogPage(query, rows.take(CatalogQuery.PAGE_SIZE), hasNext = rows.size > CatalogQuery.PAGE_SIZE)
    }
}
