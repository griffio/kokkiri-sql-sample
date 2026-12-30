package griffio.bookreviews.records

import griffio.bookreviews.db.gen.UsersUserId
import griffio.bookreviews.db.gen.authenticateUser
import griffio.bookreviews.db.gen.emailExists
import griffio.bookreviews.db.gen.insertUser
import griffio.bookreviews.db.gen.userById
import griffio.bookreviews.db.gen.usernameExists
import java.sql.Connection
import java.time.OffsetDateTime

data class User(
    val id: UsersUserId,
    val username: String,
    val email: String,
    val createdAt: OffsetDateTime,
) {
    companion object
}

data class NewUser(val username: String, val email: String, val password: String)

context(connection: Connection)
fun NewUser.insert(): User =
    connection.insertUser(username, email, password, ::User)

/**
 * The query always returns one row and always runs one CRYPT, whether or not
 * the username exists, so the user columns are nullable and only meaningful
 * when `authenticated` is true. Usernames match regardless of case.
 */
context(connection: Connection)
fun User.Companion.authenticate(username: String, password: String): User? =
    connection.authenticateUser(username, password)
        .takeIf { it.authenticated }
        ?.let { User(checkNotNull(it.userId), checkNotNull(it.username), checkNotNull(it.email), checkNotNull(it.createdAt)) }

context(connection: Connection)
fun User.Companion.byId(userId: UsersUserId): User? =
    connection.userById(userId, ::User)

/** Case-insensitive, matching the unique index on LOWER(username). */
context(connection: Connection)
fun User.Companion.usernameExists(username: String): Boolean =
    connection.usernameExists(username)

context(connection: Connection)
fun User.Companion.emailExists(email: String): Boolean =
    connection.emailExists(email)
