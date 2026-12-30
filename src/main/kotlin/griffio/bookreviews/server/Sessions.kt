package griffio.bookreviews.server

import griffio.bookreviews.db.gen.UsersUserId
import griffio.bookreviews.records.CurrentUser
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.session
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.sessions.SessionTransportTransformerMessageAuthentication
import io.ktor.server.sessions.Sessions
import io.ktor.server.sessions.cookie
import io.ktor.server.sessions.get
import io.ktor.server.sessions.sessions
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.Serializable

/** How long a login lasts. Enforced on the server, not only by the cookie's Max-Age. */
val SESSION_LIFETIME: Duration = Duration.ofDays(7)

/**
 * The signed session cookie. [issuedAt] is epoch seconds; a cookie from before
 * it existed decodes with 0 and so has already expired. [userId] stays a plain
 * Long at this serialization boundary; the generated [UsersUserId] value class
 * is deliberately not part of the cookie format.
 */
@Serializable
data class UserSession(val userId: Long, val username: String, val issuedAt: Long = 0) {
    val isExpired: Boolean
        get() = Instant.ofEpochSecond(issuedAt).plus(SESSION_LIFETIME).isBefore(Instant.now())

    companion object {
        fun issue(userId: UsersUserId, username: String): UserSession =
            UserSession(userId.value, username, Instant.now().epochSecond)
    }
}

fun UserSession.toCurrentUser(): CurrentUser = CurrentUser(UsersUserId(userId), username)

val ApplicationCall.isHtmx: Boolean
    get() = request.headers["HX-Request"] == "true"

/**
 * The viewer for pages anyone may see. An expired session reads as logged
 * out. Routes that act for the user go through [Authentication] instead,
 * which also checks the user still exists.
 */
val ApplicationCall.currentUser: CurrentUser?
    get() = sessions.get<UserSession>()?.takeUnless { it.isExpired }?.toCurrentUser()

/**
 * @param secureCookie mark the cookie Secure. Only behind HTTPS: Ktor refuses
 *   to set a Secure cookie over plain HTTP.
 * @param isCurrent whether the session still names a real user — a database
 *   that was recreated can hand the same id to someone else.
 */
fun Application.configureSessions(
    secret: String,
    secureCookie: Boolean = false,
    isCurrent: suspend (UserSession) -> Boolean,
) {
    install(Sessions) {
        cookie<UserSession>("book_session") {
            cookie.path = "/"
            cookie.httpOnly = true
            cookie.secure = secureCookie
            cookie.maxAgeInSeconds = SESSION_LIFETIME.seconds
            cookie.extensions["SameSite"] = "Lax"
            transform(SessionTransportTransformerMessageAuthentication(secret.toByteArray()))
        }
    }
    install(Authentication) {
        session<UserSession>("session") {
            validate { session -> session.takeIf { !it.isExpired && isCurrent(it) } }
            challenge {
                if (call.isHtmx) {
                    call.response.headers.append("HX-Redirect", "/login")
                    call.respond(HttpStatusCode.Unauthorized)
                } else {
                    call.respondRedirect("/login")
                }
            }
        }
    }
}
