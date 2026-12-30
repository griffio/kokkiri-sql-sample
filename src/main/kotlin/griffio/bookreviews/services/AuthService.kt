package griffio.bookreviews.services

import griffio.bookreviews.db.Db
import griffio.bookreviews.db.gen.UsersUserId
import griffio.bookreviews.db.violatedUniqueConstraint
import griffio.bookreviews.records.NewUser
import griffio.bookreviews.records.User
import griffio.bookreviews.records.authenticate
import griffio.bookreviews.records.byId
import griffio.bookreviews.records.emailExists
import griffio.bookreviews.records.insert
import griffio.bookreviews.records.usernameExists
import griffio.bookreviews.validation.validate
import java.sql.SQLException

sealed interface RegisterOutcome {
    data class Created(val user: User) : RegisterOutcome
    data object UsernameTaken : RegisterOutcome
    data object EmailTaken : RegisterOutcome
}

class AuthService(private val db: Db) {

    suspend fun register(username: String, email: String, password: String): RegisterOutcome {
        validate {
            rule(username.length in 3..32, "username must be 3 to 32 characters")
            rule(username.all { it.isLetterOrDigit() || it == '_' }, "username may only contain letters, digits and underscores")
            rule(email.contains('@') && email.length <= 254, "enter a valid email address")
            rule(password.length >= 8, "password must be at least 8 characters")
            // bcrypt reads only the first 72 bytes; anything after would be ignored silently.
            rule(
                password.toByteArray(Charsets.UTF_8).size <= MAX_PASSWORD_BYTES,
                "password must be at most $MAX_PASSWORD_BYTES bytes (fewer characters if it uses accents or emoji)",
            )
        }
        return try {
            db.transaction {
                when {
                    User.usernameExists(username) -> RegisterOutcome.UsernameTaken
                    User.emailExists(email) -> RegisterOutcome.EmailTaken
                    else -> RegisterOutcome.Created(NewUser(username, email, password).insert())
                }
            }
        } catch (e: SQLException) {
            // Two registrations racing past the checks above: the unique indexes
            // decide, and the loser gets the same outcome as if it had lost the check.
            when (e.violatedUniqueConstraint()) {
                USERNAME_INDEX -> RegisterOutcome.UsernameTaken
                EMAIL_INDEX -> RegisterOutcome.EmailTaken
                else -> throw e
            }
        }
    }

    suspend fun login(username: String, password: String): User? = db.transaction {
        User.authenticate(username, password)
    }

    /** Whether a session still names a real user, the same one it was issued for. */
    suspend fun isCurrent(userId: UsersUserId, username: String): Boolean = db.transaction {
        User.byId(userId)?.username == username
    }

    private companion object {
        const val MAX_PASSWORD_BYTES = 72
        const val USERNAME_INDEX = "users_username_lower"
        const val EMAIL_INDEX = "users_email_lower"
    }
}
