package griffio.bookreviews.records

import griffio.bookreviews.db.gen.AuthorsAuthorId
import griffio.bookreviews.db.gen.BooksBookId
import griffio.bookreviews.db.gen.GenresGenreId
import griffio.bookreviews.db.gen.allAuthors
import griffio.bookreviews.db.gen.allGenres
import griffio.bookreviews.db.gen.authorsForBook
import griffio.bookreviews.db.gen.bookById
import griffio.bookreviews.db.gen.bookRatingSummary
import griffio.bookreviews.db.gen.bookSummaries
import griffio.bookreviews.db.gen.booksByIds
import griffio.bookreviews.db.gen.countBooks
import griffio.bookreviews.db.gen.genresForBook
import griffio.bookreviews.db.gen.insertAuthor
import griffio.bookreviews.db.gen.insertBook
import griffio.bookreviews.db.gen.insertGenre
import griffio.bookreviews.db.gen.LinkAuthorParams
import griffio.bookreviews.db.gen.LinkGenreParams
import griffio.bookreviews.db.gen.linkAuthor
import griffio.bookreviews.db.gen.linkAuthorBatch
import griffio.bookreviews.db.gen.linkGenre
import griffio.bookreviews.db.gen.linkGenreBatch
import java.sql.Connection
import java.time.OffsetDateTime

data class Book(
    val id: BooksBookId,
    val title: String,
    val description: String?,
    val publishedYear: Int?,
    val createdAt: OffsetDateTime,
) {
    companion object
}

data class NewBook(val title: String, val description: String?, val publishedYear: Int?)

data class Author(val id: AuthorsAuthorId, val name: String) {
    companion object
}

data class Genre(val id: GenresGenreId, val name: String) {
    companion object
}

data class BookSummary(
    val bookId: BooksBookId,
    val title: String,
    val publishedYear: Int?,
    val avgRating: Double?,
    val reviewCount: Long,
    // ARRAY(SELECT ... ORDER BY name): ordered, empty rather than NULL for a
    // book with no authors, and never split on a comma inside a name. The
    // elements are `String?` because any Postgres array may hold NULL; these
    // never do, since the names are NOT NULL, but the type cannot know that.
    val authorNames: List<String?>,
    val genreNames: List<String?>,
)

data class RatingSummary(val avgRating: Double?, val reviewCount: Long)

/** How the catalogue is ordered. Ties always fall back to the title. */
enum class BookSort {
    TITLE, RATING, REVIEWS;

    companion object {
        fun from(value: String?): BookSort = entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: TITLE
    }
}

/**
 * Every filter is optional and passed through as NULL, which the query reads
 * as "any". A null [limit] is no limit.
 */
context(connection: Connection)
fun Book.Companion.summaries(
    genreId: GenresGenreId? = null,
    authorId: AuthorsAuthorId? = null,
    search: String? = null,
    sort: BookSort = BookSort.TITLE,
    limit: Long? = null,
    offset: Long = 0,
): List<BookSummary> =
    connection.bookSummaries(genreId, authorId, search, sort.name.lowercase(), limit, offset, ::BookSummary)

context(connection: Connection)
fun Book.Companion.byId(bookId: BooksBookId): Book? =
    connection.bookById(bookId, ::Book)

/**
 * The collection goes over the wire as one `bigint[]`, bound with a single
 * `setArray` — see `= ANY($1::bigint[])` in books.sql. pgd's array parameters
 * stay `List<Long?>` (a Postgres array may hold NULL in any slot), so the
 * [BooksBookId] wrappers are unwrapped at the generated boundary.
 */
context(connection: Connection)
fun Book.Companion.byIds(bookIds: List<BooksBookId>): List<Book> =
    connection.booksByIds(bookIds.map { it.value }, ::Book)

context(connection: Connection)
fun Book.Companion.count(): Long =
    connection.countBooks()

context(connection: Connection)
fun NewBook.insert(): Book =
    connection.insertBook(title, description, publishedYear, ::Book)

context(connection: Connection)
fun Book.authors(): List<Author> =
    connection.authorsForBook(id, ::Author)

context(connection: Connection)
fun Book.genres(): List<Genre> =
    connection.genresForBook(id, ::Genre)

context(connection: Connection)
fun Book.ratingSummary(): RatingSummary =
    connection.bookRatingSummary(id, ::RatingSummary)

context(connection: Connection)
fun Book.addAuthor(author: Author) {
    connection.linkAuthor(id, author.id)
}

context(connection: Connection)
fun Book.addGenre(genre: Genre) {
    connection.linkGenre(id, genre.id)
}

/**
 * Batched forms of [addAuthor] and [addGenre]. `-- batch` on the link queries
 * generates a second entry point that binds every row into one
 * `PreparedStatement`, so N links cost one round trip instead of N. They take
 * pairs rather than a `Book` receiver because the case worth batching is the
 * whole catalogue at once, not one book's two or three links.
 *
 * The returned counts are one per row, in order. Note that setting
 * `reWriteBatchedInserts=true` on the JDBC URL would make pgjdbc collapse these
 * into a single multi-row INSERT and return `SUCCESS_NO_INFO` instead, so do
 * not branch on the counts without checking for it.
 */
context(connection: Connection)
fun linkAuthors(links: Iterable<Pair<Book, Author>>): IntArray =
    connection.linkAuthorBatch(links.map { (book, author) -> LinkAuthorParams(book.id, author.id) })

context(connection: Connection)
fun linkGenres(links: Iterable<Pair<Book, Genre>>): IntArray =
    connection.linkGenreBatch(links.map { (book, genre) -> LinkGenreParams(book.id, genre.id) })

context(connection: Connection)
fun Author.Companion.create(name: String): Author =
    connection.insertAuthor(name, ::Author)

context(connection: Connection)
fun Author.Companion.all(): List<Author> =
    connection.allAuthors(::Author)

context(connection: Connection)
fun Genre.Companion.create(name: String): Genre =
    connection.insertGenre(name, ::Genre)

context(connection: Connection)
fun Genre.Companion.all(): List<Genre> =
    connection.allGenres(::Genre)
