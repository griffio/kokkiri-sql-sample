package griffio.bookreviews

import griffio.bookreviews.db.Db
import griffio.bookreviews.db.createDataSource
import griffio.bookreviews.db.gen.UsersUserId
import griffio.bookreviews.db.migrate
import griffio.bookreviews.server.configureSessions
import griffio.bookreviews.server.configureStatusPages
import griffio.bookreviews.server.routes.authRoutes
import griffio.bookreviews.server.routes.bookRoutes
import griffio.bookreviews.server.routes.recommendationRoutes
import griffio.bookreviews.server.routes.reviewRoutes
import griffio.bookreviews.services.AuthService
import griffio.bookreviews.services.BookService
import griffio.bookreviews.services.RecommendationService
import griffio.bookreviews.services.ReviewService
import griffio.bookreviews.services.seed
import io.ktor.server.application.Application
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticResources
import io.ktor.server.netty.Netty
import io.ktor.server.routing.routing
import java.security.SecureRandom
import java.util.Base64
import org.slf4j.LoggerFactory

data class AppConfig(
    val port: Int,
    val databaseUrl: String,
    val databaseUser: String,
    val databasePassword: String,
    val sessionSecret: String,
    /** Mark the session cookie Secure. Set COOKIE_SECURE=true only when served over HTTPS. */
    val secureCookie: Boolean,
) {
    companion object {
        /** The signing key must be at least as long as the HMAC-SHA256 output. */
        const val MIN_SESSION_SECRET_LENGTH = 32

        private val log = LoggerFactory.getLogger(AppConfig::class.java)

        fun fromEnv(): AppConfig = AppConfig(
            port = System.getenv("PORT")?.toIntOrNull() ?: 8080,
            databaseUrl = System.getenv("DATABASE_URL") ?: "jdbc:postgresql://localhost:5432/book-reviews",
            databaseUser = System.getenv("DATABASE_USER") ?: "postgres",
            databasePassword = System.getenv("DATABASE_PASSWORD") ?: "",
            sessionSecret = sessionSecret(System.getenv("SESSION_SECRET")),
            secureCookie = System.getenv("COOKIE_SECURE").toBoolean(),
        )

        /**
         * There is no default secret to forget to change. Without SESSION_SECRET
         * the process signs with a random key: sessions work, but do not
         * survive a restart, and nobody can forge one from a key in the source.
         * A configured secret that is too short to be a key is refused.
         */
        fun sessionSecret(configured: String?): String = when {
            configured == null -> {
                log.warn("SESSION_SECRET is not set; signing sessions with a random key, so logins end on restart.")
                ByteArray(MIN_SESSION_SECRET_LENGTH)
                    .also { SecureRandom().nextBytes(it) }
                    .let { Base64.getEncoder().encodeToString(it) }
            }

            configured.length < MIN_SESSION_SECRET_LENGTH ->
                error("SESSION_SECRET must be at least $MIN_SESSION_SECRET_LENGTH characters.")

            else -> configured
        }
    }
}

fun main() {
    val config = AppConfig.fromEnv()
    val dataSource = createDataSource(config.databaseUrl, config.databaseUser, config.databasePassword)
    migrate(dataSource)
    val db = Db(dataSource)
    seed(db)
    embeddedServer(Netty, port = config.port) {
        module(db, config.sessionSecret, config.secureCookie)
    }.start(wait = true)
}

fun Application.module(db: Db, sessionSecret: String, secureCookie: Boolean = false) {
    val auth = AuthService(db)
    configureSessions(sessionSecret, secureCookie) { auth.isCurrent(UsersUserId(it.userId), it.username) }
    configureStatusPages()
    val books = BookService(db)
    val reviews = ReviewService(db)
    val recommendations = RecommendationService(db)
    routing {
        staticResources("/static", "web")
        authRoutes(auth)
        bookRoutes(books)
        reviewRoutes(reviews)
        recommendationRoutes(recommendations)
    }
}
