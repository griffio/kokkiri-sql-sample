package griffio.bookreviews.services

import griffio.bookreviews.db.Db
import griffio.bookreviews.db.context
import griffio.bookreviews.records.CurrentUser
import griffio.bookreviews.records.RecommendedBook
import griffio.bookreviews.records.TopRatedBook
import griffio.bookreviews.records.forMe

sealed interface Recommendations {
    data class Personal(val items: List<RecommendedBook>) : Recommendations
    data class Popular(val items: List<TopRatedBook>) : Recommendations
}

class RecommendationService(private val db: Db) {

    // The transaction supplies the Connection context; context(me) adds the
    // second one, so the record functions see context(Connection, CurrentUser).
    suspend fun forUser(me: CurrentUser): Recommendations = db.transaction {
        context(me) {
            val personal = RecommendedBook.forMe()
            if (personal.isNotEmpty()) Recommendations.Personal(personal)
            else Recommendations.Popular(TopRatedBook.forMe())
        }
    }
}
