package griffio.bookreviews.records

/** The authenticated viewer, threaded as a context parameter alongside the transaction's [java.sql.Connection]. */
data class CurrentUser(val userId: Long, val username: String)
