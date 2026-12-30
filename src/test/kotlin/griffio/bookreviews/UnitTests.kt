package griffio.bookreviews

import de.infix.testBalloon.framework.core.testSuite
import griffio.bookreviews.db.gen.AuthorsAuthorId
import griffio.bookreviews.db.gen.GenresGenreId
import griffio.bookreviews.db.gen.UsersUserId
import griffio.bookreviews.records.BookSort
import griffio.bookreviews.records.Rating
import griffio.bookreviews.server.SESSION_LIFETIME
import griffio.bookreviews.server.UserSession
import griffio.bookreviews.services.CatalogQuery
import griffio.bookreviews.validation.ValidationException
import griffio.bookreviews.validation.validate
import griffio.bookreviews.views.toQueryString
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

val RatingTests by testSuite {
    test("accepts whole and half points from 1.0 to 5.0") {
        assertEquals(1.0, Rating(1.0).value)
        assertEquals(3.5, Rating(3.5).value)
        assertEquals(5.0, Rating(5.0).value)
    }

    test("rejects values out of range") {
        assertFailsWith<IllegalArgumentException> { Rating(0.5) }
        assertFailsWith<IllegalArgumentException> { Rating(5.5) }
    }

    test("rejects quarter points") {
        assertFailsWith<IllegalArgumentException> { Rating(3.25) }
    }

    test("parses form input leniently") {
        assertEquals(Rating(4.5), Rating.parse("4.5"))
        assertNull(Rating.parse("4.75"))
        assertNull(Rating.parse("banana"))
        assertNull(Rating.parse(null))
    }

    test("displays whole points without decimals") {
        assertEquals("4", Rating(4.0).display())
        assertEquals("4.5", Rating(4.5).display())
    }
}

val ValidationTests by testSuite {
    test("collects all failing rules") {
        val failure = assertFailsWith<ValidationException> {
            validate {
                rule(false, "first problem")
                rule(true, "not a problem")
                rule(false, "second problem")
            }
        }
        assertEquals(listOf("first problem", "second problem"), failure.errors)
    }

    test("passes silently when all rules hold") {
        validate {
            rule(true, "fine")
        }
    }
}

val SessionTests by testSuite {
    test("a freshly issued session is live, and one past its lifetime is expired") {
        assertFalse(UserSession.issue(UsersUserId(1), "demo").isExpired)
        val stale = Instant.now().minus(SESSION_LIFETIME).minusSeconds(60).epochSecond
        assertTrue(UserSession(1, "demo", issuedAt = stale).isExpired)
    }

    test("a cookie from before sessions carried a timestamp has already expired") {
        assertTrue(UserSession(1, "demo").isExpired)
    }

    test("without SESSION_SECRET each process signs with its own random key") {
        val first = AppConfig.sessionSecret(null)
        assertTrue(first.length >= AppConfig.MIN_SESSION_SECRET_LENGTH)
        assertNotEquals(first, AppConfig.sessionSecret(null))
    }

    test("a SESSION_SECRET too short to be a key is refused") {
        assertFailsWith<IllegalStateException> { AppConfig.sessionSecret("change-me") }
        val configured = "x".repeat(AppConfig.MIN_SESSION_SECRET_LENGTH)
        assertEquals(configured, AppConfig.sessionSecret(configured))
    }
}

val CatalogLinkTests by testSuite {
    test("the default view has an empty query string") {
        assertEquals("", CatalogQuery().toQueryString())
    }

    test("every non-default part of the view survives into the link, encoded") {
        val query = CatalogQuery(genreId = GenresGenreId(3), authorId = AuthorsAuthorId(7), search = "le guin & co", sort = BookSort.RATING, page = 2)
        assertEquals("genre=3&author=7&q=le+guin+%26+co&sort=rating&page=2", query.toQueryString())
    }
}
