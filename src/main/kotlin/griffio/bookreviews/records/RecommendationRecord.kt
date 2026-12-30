package griffio.bookreviews.records

import griffio.bookreviews.db.gen.BooksBookId
import griffio.bookreviews.db.gen.recommendForUser
import griffio.bookreviews.db.gen.topRatedBooks
import java.sql.Connection

data class RecommendedBook(
    val bookId: BooksBookId,
    val title: String,
    val sharedGenres: Long,
    val sharedAuthors: Long,
    // Long, not Int: the score is a sum of COUNT(*)s, which Postgres returns as
    // bigint. SqlDelight narrowed it to Int.
    val score: Long,
    val avgRating: Double?,
    val authorNames: List<String?>,
    val genreNames: List<String?>,
) {
    companion object
}

data class TopRatedBook(
    val bookId: BooksBookId,
    val title: String,
    val avgRating: Double?,
    val reviewCount: Long,
    val authorNames: List<String?>,
    val genreNames: List<String?>,
) {
    companion object
}

context(connection: Connection, me: CurrentUser)
fun RecommendedBook.Companion.forMe(limit: Long = 12): List<RecommendedBook> =
    connection.recommendForUser(me.userId, limit, ::RecommendedBook)

context(connection: Connection, me: CurrentUser)
fun TopRatedBook.Companion.forMe(limit: Long = 12): List<TopRatedBook> =
    connection.topRatedBooks(me.userId, limit, ::TopRatedBook)
