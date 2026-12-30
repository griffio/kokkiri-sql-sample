package griffio.bookreviews.services

import griffio.bookreviews.db.Db
import griffio.bookreviews.db.gen.BooksBookId
import griffio.bookreviews.records.Book
import griffio.bookreviews.records.CurrentUser
import griffio.bookreviews.records.Rating
import griffio.bookreviews.records.RatingSummary
import griffio.bookreviews.records.Review
import griffio.bookreviews.records.ReviewWithUser
import griffio.bookreviews.records.byId
import griffio.bookreviews.records.delete
import griffio.bookreviews.records.find
import griffio.bookreviews.records.forBook
import griffio.bookreviews.records.ratingSummary
import griffio.bookreviews.records.save
import griffio.bookreviews.validation.validate

sealed interface ReviewOutcome {
    data class Saved(
        val review: Review,
        val summary: RatingSummary,
        val reviews: List<ReviewWithUser>,
    ) : ReviewOutcome

    data class Removed(
        val summary: RatingSummary,
        val reviews: List<ReviewWithUser>,
    ) : ReviewOutcome

    data object BookNotFound : ReviewOutcome
}

class ReviewService(private val db: Db) {

    suspend fun submit(me: CurrentUser, bookId: BooksBookId, rating: Rating, body: String?): ReviewOutcome {
        validate {
            rule((body?.length ?: 0) <= 4000, "review must be at most 4000 characters")
        }
        return db.transaction {
            val book = Book.byId(bookId) ?: return@transaction ReviewOutcome.BookNotFound
            // An upsert, not find-then-insert: a double-submitted form would race
            // the second insert into UNIQUE (book_id, user_id).
            val saved = Review(bookId = bookId, userId = me.userId, rating = rating, body = body).save()
            ReviewOutcome.Saved(saved, book.ratingSummary(), Review.forBook(bookId))
        }
    }

    suspend fun remove(me: CurrentUser, bookId: BooksBookId): ReviewOutcome = db.transaction {
        val book = Book.byId(bookId) ?: return@transaction ReviewOutcome.BookNotFound
        Review.find(bookId, me.userId)?.delete()
        ReviewOutcome.Removed(book.ratingSummary(), Review.forBook(bookId))
    }
}
