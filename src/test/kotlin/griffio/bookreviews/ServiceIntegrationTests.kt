package griffio.bookreviews

import de.infix.testBalloon.framework.core.testSuite
import griffio.bookreviews.db.gen.BooksBookId
import griffio.bookreviews.db.gen.UsersUserId
import griffio.bookreviews.records.BookSort
import griffio.bookreviews.records.CurrentUser
import griffio.bookreviews.records.Rating
import griffio.bookreviews.services.AuthService
import griffio.bookreviews.services.BookService
import griffio.bookreviews.services.CatalogQuery
import griffio.bookreviews.services.Recommendations
import griffio.bookreviews.services.RecommendationService
import griffio.bookreviews.services.RegisterOutcome
import griffio.bookreviews.services.ReviewOutcome
import griffio.bookreviews.services.ReviewService
import griffio.bookreviews.services.seed
import griffio.bookreviews.validation.ValidationException
import kotlin.system.measureNanoTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

val ServiceIntegrationTests by testSuite {

    val auth = AuthService(seededDb)
    val books = BookService(seededDb)
    val reviews = ReviewService(seededDb)
    val recommendations = RecommendationService(seededDb)

    suspend fun demo(): CurrentUser =
        assertNotNull(auth.login("demo", "password123")).let { CurrentUser(it.id, it.username) }

    suspend fun bookNamed(title: String) = books.catalog(CatalogQuery(search = title)).books.first { it.title == title }

    test("the seeder built the catalogue exactly once") {
        assertEquals(13, books.catalog(CatalogQuery()).books.size)
        seed(seededDb) // idempotent: the guard sees books already there
        assertEquals(13, books.catalog(CatalogQuery()).books.size)
    }

    test("register enforces its rules and reports taken names as outcomes, not exceptions") {
        assertIs<RegisterOutcome.Created>(auth.register("newbie", "newbie@example.com", "password123"))
        assertIs<RegisterOutcome.UsernameTaken>(auth.register("demo", "other@example.com", "password123"))
        assertIs<RegisterOutcome.UsernameTaken>(auth.register("DEMO", "other@example.com", "password123"))
        assertIs<RegisterOutcome.EmailTaken>(auth.register("other", "DEMO@example.com", "password123"))
        assertFailsWith<ValidationException> { auth.register("ab", "ab@example.com", "password123") }
    }

    test("a password bcrypt would truncate is refused rather than silently shortened") {
        val failure = assertFailsWith<ValidationException> {
            auth.register("longpass", "longpass@example.com", "x".repeat(73))
        }
        assertTrue(failure.errors.single().contains("72 bytes"), failure.errors.toString())
        // 72 bytes counts bytes, not characters: 25 three-byte characters is 75.
        assertFailsWith<ValidationException> { auth.register("longpass", "longpass@example.com", "€".repeat(25)) }
        assertIs<RegisterOutcome.Created>(auth.register("longpass", "longpass@example.com", "x".repeat(72)))
    }

    test("two registrations racing for one username get one account and one UsernameTaken") {
        val outcomes = coroutineScope {
            (1..2).map { n -> async { auth.register("racer", "racer$n@example.com", "password123") } }.awaitAll()
        }
        assertEquals(1, outcomes.count { it is RegisterOutcome.Created }, outcomes.toString())
        assertEquals(1, outcomes.count { it is RegisterOutcome.UsernameTaken }, outcomes.toString())
    }

    test("login round-trips through pgcrypto, ignoring the case of the username") {
        assertNotNull(auth.login("demo", "password123"))
        assertEquals("demo", auth.login("Demo", "password123")?.username)
        assertNull(auth.login("demo", "not-the-password"))
        assertNull(auth.login("nobody-at-all", "password123"))
    }

    test("an unknown username costs a hash, the same as a wrong password") {
        auth.login("demo", "warm-up")
        val wrongPassword = (1..3).sumOf { measureNanoTime { auth.login("demo", "not-the-password") } }
        val unknownUser = (1..3).sumOf { measureNanoTime { auth.login("nobody-at-all", "not-the-password") } }
        // Without the dummy hash the unknown path skips bcrypt entirely and is
        // orders of magnitude faster; half is a generous margin for noise.
        assertTrue(
            unknownUser > wrongPassword / 2,
            "unknown user took ${unknownUser / 1_000_000}ms, wrong password ${wrongPassword / 1_000_000}ms",
        )
    }

    test("a session is current only while its user exists under the same name") {
        val me = demo()
        assertTrue(auth.isCurrent(me.userId, me.username))
        assertTrue(!auth.isCurrent(me.userId, "someone-else"))
        assertTrue(!auth.isCurrent(UsersUserId(-1), me.username))
    }

    test("sorting, filtering, searching and paging the catalogue") {
        val byTitle = books.catalog(CatalogQuery(sort = BookSort.TITLE)).books
        assertEquals(byTitle.map { it.title }.sorted(), byTitle.map { it.title })

        val byRating = books.catalog(CatalogQuery(sort = BookSort.RATING)).books
        assertEquals("The Hobbit", byRating.first().title)
        // Unrated books sort after every rated one.
        assertEquals(byRating.indexOfFirst { it.avgRating == null }, byRating.count { it.avgRating != null })

        val catalog = books.browse(CatalogQuery())
        val fantasy = assertNotNull(catalog.filters.genres.firstOrNull { it.name == "Fantasy" })
        val filtered = books.catalog(CatalogQuery(genreId = fantasy.id)).books
        assertEquals(listOf("The Fellowship of the Ring", "The Hobbit"), filtered.map { it.title })
        assertTrue(filtered.all { "Fantasy" in it.genreNames })

        assertEquals(listOf("1984", "Animal Farm"), books.catalog(CatalogQuery(search = "orwell")).books.map { it.title })

        val first = books.catalog(CatalogQuery())
        assertTrue(!first.hasNext, "13 books fit on one page of ${CatalogQuery.PAGE_SIZE}")
        assertEquals(emptyList(), books.catalog(CatalogQuery(page = 2)).books)
    }

    test("a catalogue query normalises what the browser sent") {
        val query = CatalogQuery.of(genreId = null, authorId = null, search = "   ", sort = BookSort.TITLE, page = -3)
        assertNull(query.search)
        assertEquals(1, query.page)
        assertEquals(CatalogQuery.MAX_SEARCH_LENGTH, CatalogQuery.of(null, null, "x".repeat(500), BookSort.TITLE, null).search?.length)
    }

    test("a review is submitted, updated in place, and removed") {
        val me = demo()
        val frankenstein = bookNamed("Frankenstein")
        val before = assertNotNull(books.detail(frankenstein.bookId, me)).summary.reviewCount

        val saved = assertIs<ReviewOutcome.Saved>(reviews.submit(me, frankenstein.bookId, Rating(4.5), "Poor creature."))
        assertEquals(Rating(4.5), saved.review.rating)
        assertEquals(before + 1, saved.summary.reviewCount)

        val updated = assertIs<ReviewOutcome.Saved>(reviews.submit(me, frankenstein.bookId, Rating(2.5), null))
        assertEquals(Rating(2.5), updated.review.rating)
        // Updated in place, not inserted again — the UNIQUE (book_id, user_id) holds.
        assertEquals(before + 1, updated.summary.reviewCount)
        assertEquals(saved.review.id, updated.review.id)
        assertNull(updated.review.body)

        val removed = assertIs<ReviewOutcome.Removed>(reviews.remove(me, frankenstein.bookId))
        assertEquals(before, removed.summary.reviewCount)
    }

    test("a double-submitted review is saved once, not a unique violation") {
        val me = demo()
        val animalFarm = bookNamed("Animal Farm")
        val outcomes = coroutineScope {
            (1..4).map { async { reviews.submit(me, animalFarm.bookId, Rating(3.0), "Four clicks.") } }.awaitAll()
        }
        assertTrue(outcomes.all { it is ReviewOutcome.Saved }, outcomes.toString())
        assertEquals(1L, assertNotNull(books.detail(animalFarm.bookId, me)).summary.reviewCount)
        reviews.remove(me, animalFarm.bookId)
    }

    test("a review against a missing book is an outcome, not a foreign key error") {
        assertIs<ReviewOutcome.BookNotFound>(reviews.submit(demo(), BooksBookId(-1), Rating(3.0), null))
    }

    test("recommendations are personal for a reader with likes and popular for a new one") {
        val personal = assertIs<Recommendations.Personal>(recommendations.forUser(demo()))
        // demo rated Dune 4.5 and The Hobbit 5.0, so Tolkien's other book scores
        // highest: shared author (weight 2) plus two shared genres.
        assertEquals("The Fellowship of the Ring", personal.items.first().title)
        assertTrue(personal.items.first().score > 0)
        assertTrue(personal.items.none { it.title == "Dune" || it.title == "The Hobbit" })

        val stranger = assertIs<RegisterOutcome.Created>(
            auth.register("stranger", "stranger@example.com", "password123"),
        ).user
        val popular = assertIs<Recommendations.Popular>(
            recommendations.forUser(CurrentUser(stranger.id, stranger.username)),
        )
        assertTrue(popular.items.isNotEmpty())
        // Best average first, ties by review count then title: deterministic under LIMIT.
        val averages = popular.items.map { it.avgRating ?: 0.0 }
        assertEquals(averages.sortedDescending(), averages)
    }
}
