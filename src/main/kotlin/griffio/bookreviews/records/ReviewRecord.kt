package griffio.bookreviews.records

import griffio.bookreviews.db.gen.BooksBookId
import griffio.bookreviews.db.gen.ReviewsReviewId
import griffio.bookreviews.db.gen.UsersUserId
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
    val id: ReviewsReviewId? = null,
    val bookId: BooksBookId,
    val userId: UsersUserId,
    val rating: Rating,
    val body: String?,
    val createdAt: OffsetDateTime? = null,
    val updatedAt: OffsetDateTime? = null,
) {
    companion object
}

data class ReviewWithUser(
    val id: ReviewsReviewId,
    val bookId: BooksBookId,
    val userId: UsersUserId,
    val username: String,
    val rating: Rating,
    val body: String?,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime,
)

/**
 * These two are the column adapter, written as ordinary Kotlin.
 *
 * pgd has no general adapter mechanism: `rating` is a NUMERIC column, so it
 * arrives as a [BigDecimal] and the value class is rebuilt here. Key columns
 * arrive as their schema-derived value classes already. Because the generated
 * query takes the mapper as a function type, the parameter list *is* a typed
 * contract against the query — add a column or make one nullable and these stop
 * compiling, which a runtime-injected adapter could never do.
 */
private fun toReview(
    reviewId: ReviewsReviewId,
    bookId: BooksBookId,
    userId: UsersUserId,
    rating: BigDecimal,
    body: String?,
    createdAt: OffsetDateTime,
    updatedAt: OffsetDateTime,
): Review = Review(reviewId, bookId, userId, Rating.of(rating), body, createdAt, updatedAt)

private fun toReviewWithUser(
    reviewId: ReviewsReviewId,
    bookId: BooksBookId,
    userId: UsersUserId,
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
fun Review.Companion.find(bookId: BooksBookId, userId: UsersUserId): Review? =
    connection.findReview(bookId, userId, ::toReview)

context(connection: Connection)
fun Review.Companion.forBook(bookId: BooksBookId): List<ReviewWithUser> =
    connection.reviewsForBook(bookId, ::toReviewWithUser)
