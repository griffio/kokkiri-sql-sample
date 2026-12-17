package griffio.bookreviews.records

import griffio.bookreviews.db.gen.deleteReview
import griffio.bookreviews.db.gen.findReview
import griffio.bookreviews.db.gen.insertReview
import griffio.bookreviews.db.gen.reviewsForBook
import griffio.bookreviews.db.gen.saveReview
import griffio.bookreviews.db.gen.updateReview
import java.math.BigDecimal
import java.sql.Connection
import java.time.OffsetDateTime

data class Review(
    val id: Long? = null,
    val bookId: Long,
    val userId: Long,
    val rating: Rating,
    val body: String?,
    val createdAt: OffsetDateTime? = null,
    val updatedAt: OffsetDateTime? = null,
) {
    companion object
}

data class ReviewWithUser(
    val id: Long,
    val bookId: Long,
    val userId: Long,
    val username: String,
    val rating: Rating,
    val body: String?,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime,
)

/**
 * These two are the column adapter, written as ordinary Kotlin.
 *
 * pgd has no adapter mechanism: `rating` is a NUMERIC column, so it arrives as
 * a [BigDecimal] and the value class is rebuilt here. Because the generated
 * query takes the mapper as a function type, the parameter list *is* a typed
 * contract against the query — add a column or make one nullable and these stop
 * compiling, which a runtime-injected adapter could never do.
 */
private fun toReview(
    reviewId: Long,
    bookId: Long,
    userId: Long,
    rating: BigDecimal,
    body: String?,
    createdAt: OffsetDateTime,
    updatedAt: OffsetDateTime,
): Review = Review(reviewId, bookId, userId, Rating.of(rating), body, createdAt, updatedAt)

private fun toReviewWithUser(
    reviewId: Long,
    bookId: Long,
    userId: Long,
    username: String,
    rating: BigDecimal,
    body: String?,
    createdAt: OffsetDateTime,
    updatedAt: OffsetDateTime,
): ReviewWithUser = ReviewWithUser(reviewId, bookId, userId, username, Rating.of(rating), body, createdAt, updatedAt)

context(connection: Connection)
fun Review.insert(): Review =
    connection.insertReview(bookId, userId, rating.toNumeric(), body, ::toReview)

/** Inserts this reader's review of the book, or replaces the one already there, in one statement. */
context(connection: Connection)
fun Review.save(): Review =
    connection.saveReview(bookId, userId, rating.toNumeric(), body, ::toReview)

context(connection: Connection)
fun Review.update(): Review =
    connection.updateReview(rating.toNumeric(), body, requireNotNull(id) { "review has no id" }, ::toReview)

context(connection: Connection)
fun Review.delete() {
    connection.deleteReview(requireNotNull(id) { "review has no id" })
}

context(connection: Connection)
fun Review.Companion.find(bookId: Long, userId: Long): Review? =
    connection.findReview(bookId, userId, ::toReview)

context(connection: Connection)
fun Review.Companion.forBook(bookId: Long): List<ReviewWithUser> =
    connection.reviewsForBook(bookId, ::toReviewWithUser)
