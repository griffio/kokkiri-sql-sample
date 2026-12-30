package griffio.bookreviews.records

import griffio.bookreviews.db.gen.UsersUserId

/** The authenticated viewer, threaded as a context parameter alongside the transaction's [java.sql.Connection]. */
data class CurrentUser(val userId: UsersUserId, val username: String)
