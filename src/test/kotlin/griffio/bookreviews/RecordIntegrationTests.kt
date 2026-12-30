package griffio.bookreviews

import de.infix.testBalloon.framework.core.testSuite
import griffio.bookreviews.db.context
import griffio.bookreviews.db.gen.BooksBookId
import griffio.bookreviews.db.violatedUniqueConstraint
import griffio.bookreviews.records.Author
import griffio.bookreviews.records.Book
import griffio.bookreviews.records.BookSort
import griffio.bookreviews.records.CurrentUser
import griffio.bookreviews.records.Genre
import griffio.bookreviews.records.NewBook
import griffio.bookreviews.records.NewUser
import griffio.bookreviews.records.Rating
import griffio.bookreviews.records.RecommendedBook
import griffio.bookreviews.records.Review
import griffio.bookreviews.records.User
import griffio.bookreviews.records.addAuthor
import griffio.bookreviews.records.addGenre
import griffio.bookreviews.records.authenticate
import griffio.bookreviews.records.authors
import griffio.bookreviews.records.byIds
import griffio.bookreviews.records.create
import griffio.bookreviews.records.delete
import griffio.bookreviews.records.find
import griffio.bookreviews.records.forBook
import griffio.bookreviews.records.forMe
import griffio.bookreviews.records.genres
import griffio.bookreviews.records.insert
import griffio.bookreviews.records.linkAuthors
import griffio.bookreviews.records.linkGenres
import griffio.bookreviews.records.ratingSummary
import griffio.bookreviews.records.save
import griffio.bookreviews.records.summaries
import griffio.bookreviews.records.update
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

val RecordIntegrationTests by testSuite {

    test("pgcrypto hashes passwords in the database and authenticates round-trip") {
        rolledBack {
            val user = NewUser("carol", "carol@example.com", "s3cret-pass").insert()
            assertEquals("carol", user.username)
            assertNotNull(User.authenticate("carol", "s3cret-pass"))
            assertNull(User.authenticate("carol", "wrong-pass"))
            assertNull(User.authenticate("nobody", "s3cret-pass"))
        }
    }

    test("usernames match regardless of case, and are unique regardless of case") {
        rolledBack {
            NewUser("Carol", "carol@example.com", "s3cret-pass").insert()
            // The stored spelling comes back, whatever the login typed.
            assertEquals("Carol", User.authenticate("cAROL", "s3cret-pass")?.username)

            val clash = assertFailsWith<SQLException> { NewUser("carol", "other@example.com", "s3cret-pass").insert() }
            assertEquals("users_username_lower", clash.violatedUniqueConstraint())
        }
    }

    test("the value class round-trips through NUMERIC and the trigger touches updated_at") {
        rolledBack {
            val book = NewBook("Solaris", "A planet that dreams back.", 1961).insert()
            val user = NewUser("dave", "dave@example.com", "password123").insert()

            val review = Review(bookId = book.id, userId = user.id, rating = Rating(3.5), body = "Fine.").insert()
            assertEquals(Rating(3.5), review.rating)

            val updated = review.copy(rating = Rating(4.5), body = "On reflection, great.").update()
            assertEquals(Rating(4.5), updated.rating)
            assertNotNull(updated.updatedAt)
            assertTrue(updated.updatedAt >= updated.createdAt!!)

            assertEquals(1, Review.forBook(book.id).count { it.userId == user.id })
            updated.delete()
            assertNull(Review.find(book.id, user.id))
        }
    }

    test("save inserts the first time and replaces in place after that") {
        rolledBack {
            val book = NewBook("Kindred", null, 1979).insert()
            val user = NewUser("erin", "erin@example.com", "password123").insert()

            val first = Review(bookId = book.id, userId = user.id, rating = Rating(3.0), body = "Hm.").save()
            val second = Review(bookId = book.id, userId = user.id, rating = Rating(5.0), body = null).save()

            assertEquals(first.id, second.id)
            assertEquals(Rating(5.0), second.rating)
            assertNull(second.body)
            assertEquals(1L, book.ratingSummary().reviewCount)
        }
    }

    test("nullable parameters store NULL directly, with no sentinel or NULLIF") {
        rolledBack {
            val book = NewBook("Roadside Picnic", null, null).insert()
            val user = NewUser("frank", "frank@example.com", "password123").insert()

            val review = Review(bookId = book.id, userId = user.id, rating = Rating(5.0), body = null).insert()
            assertNull(review.body)
            assertNull(Review.find(book.id, user.id)?.body)
            assertNull(book.description)
            assertNull(book.publishedYear)
        }
    }

    test("a book with no authors and no genres comes back with empty, not NULL, name arrays") {
        rolledBack {
            val book = NewBook("Stalker", null, 1979).insert()

            val summary = Book.summaries().single { it.bookId == book.id }
            // SqlDelight typed STRING_AGG non-null and would have thrown here;
            // ARRAY(SELECT ...) is never NULL, and pgd now proves it.
            assertEquals(emptyList(), summary.authorNames)
            assertEquals(emptyList(), summary.genreNames)
            assertEquals(0L, summary.reviewCount)
            assertNull(summary.avgRating)
        }
    }

    test("names come back as an ordered list, so a comma in a name cannot split it") {
        rolledBack {
            val book = NewBook("Good Omens", null, 1990).insert()
            book.addAuthor(Author.create("Terry Pratchett"))
            book.addAuthor(Author.create("Gaiman, Neil"))
            book.addGenre(Genre.create("Fantasy"))

            val summary = Book.summaries().single { it.bookId == book.id }
            assertEquals(listOf("Gaiman, Neil", "Terry Pratchett"), summary.authorNames)
            assertEquals(listOf("Fantasy"), summary.genreNames)
        }
    }

    test("the genre filter selects, a NULL filter selects everything, and the average is the real average") {
        rolledBack {
            val genre = Genre.create("Slipstream")
            val book = NewBook("Annihilation", "The biologist goes in.", 2014).insert()
            NewBook("Not slipstream", null, 2001).insert()
            book.addGenre(genre)

            val alice = NewUser("alice", "alice@example.com", "password123").insert()
            val bob = NewUser("bob", "bob@example.com", "password123").insert()
            Review(bookId = book.id, userId = alice.id, rating = Rating(4.0), body = null).insert()
            Review(bookId = book.id, userId = bob.id, rating = Rating(5.0), body = null).insert()

            val filtered = Book.summaries(genreId = genre.id)
            assertEquals(listOf("Annihilation"), filtered.map { it.title })
            assertEquals(listOf("Slipstream"), filtered.single().genreNames)
            assertEquals(4.5, filtered.single().avgRating)
            assertEquals(2, Book.summaries(genreId = null).size)

            assertEquals(RatingSummaryOf(4.5, 2), book.ratingSummary().let { RatingSummaryOf(it.avgRating, it.reviewCount) })
        }
    }

    test("search matches title, description and author name") {
        rolledBack {
            val dune = NewBook("Dune", "Spice, sandworms and a desert planet.", 1965).insert()
            dune.addAuthor(Author.create("Frank Herbert"))
            NewBook("Emma", "A matchmaker in Highbury.", 1815).insert()

            assertEquals(listOf("Dune"), Book.summaries(search = "dune").map { it.title })
            assertEquals(listOf("Dune"), Book.summaries(search = "sandworm").map { it.title })
            assertEquals(listOf("Dune"), Book.summaries(search = "herbert").map { it.title })
            assertEquals(listOf("Emma"), Book.summaries(search = "matchmakers").map { it.title })
            assertEquals(emptyList(), Book.summaries(search = "zeppelin"))
        }
    }

    test("sorting happens in SQL, unrated books sort last, and ties fall back to the title") {
        rolledBack {
            val user = NewUser("gina", "gina@example.com", "password123").insert()
            val other = NewUser("hank", "hank@example.com", "password123").insert()
            val unrated = NewBook("A Unrated", null, null).insert()
            val low = NewBook("B Low", null, null).insert()
            val high = NewBook("C High", null, null).insert()
            Review(bookId = low.id, userId = user.id, rating = Rating(2.0), body = null).insert()
            Review(bookId = high.id, userId = user.id, rating = Rating(5.0), body = null).insert()
            Review(bookId = low.id, userId = other.id, rating = Rating(2.0), body = null).insert()

            assertEquals(listOf("A Unrated", "B Low", "C High"), Book.summaries(sort = BookSort.TITLE).map { it.title })
            assertEquals(listOf("C High", "B Low", "A Unrated"), Book.summaries(sort = BookSort.RATING).map { it.title })
            assertEquals(listOf("B Low", "C High", "A Unrated"), Book.summaries(sort = BookSort.REVIEWS).map { it.title })
            assertEquals(unrated.id, Book.summaries(sort = BookSort.RATING).last().bookId)
        }
    }

    test("limit and offset page through the catalogue, and a NULL limit is no limit") {
        rolledBack {
            (1..5).forEach { NewBook("Book $it", null, null).insert() }

            assertEquals(listOf("Book 1", "Book 2"), Book.summaries(limit = 2).map { it.title })
            assertEquals(listOf("Book 3", "Book 4"), Book.summaries(limit = 2, offset = 2).map { it.title })
            assertEquals(listOf("Book 5"), Book.summaries(limit = 2, offset = 4).map { it.title })
            assertEquals(5, Book.summaries(limit = null).size)
        }
    }

    test("a recommendation nobody has rated comes after rated ones with the same score") {
        rolledBack {
            val genre = Genre.create("Space Opera")
            val reader = NewUser("ivy", "ivy@example.com", "password123").insert()
            val critic = NewUser("jack", "jack@example.com", "password123").insert()
            val liked = NewBook("Liked", null, null).insert()
            val rated = NewBook("Rated", null, null).insert()
            val unrated = NewBook("Also unrated", null, null).insert()
            listOf(liked, rated, unrated).forEach { it.addGenre(genre) }
            Review(bookId = liked.id, userId = reader.id, rating = Rating(5.0), body = null).insert()
            Review(bookId = rated.id, userId = critic.id, rating = Rating(3.0), body = null).insert()

            val recommended = context(CurrentUser(reader.id, reader.username)) { RecommendedBook.forMe() }
            // Both score 1 for the shared genre. DESC alone puts NULL first,
            // which ranked the unrated book above the rated one.
            assertEquals(listOf("Rated", "Also unrated"), recommended.map { it.title })
            assertEquals(listOf(1L, 1L), recommended.map { it.score })
        }
    }

    test("a collection binds as one array parameter, empty list included") {
        rolledBack {
            val dune = NewBook("Dune (in)", null, 1965).insert()
            val hobbit = NewBook("The Hobbit (in)", null, 1937).insert()
            NewBook("Emma (in)", null, 1815).insert()

            // Unknown ids are simply absent; order comes from the query, not the argument.
            assertEquals(
                listOf(dune.title, hobbit.title),
                Book.byIds(listOf(hobbit.id, dune.id, BooksBookId(-999L))).map { it.title },
            )

            // The case an expanded `IN (?,?,?)` cannot express: `IN ()` is a
            // syntax error in Postgres, `= ANY('{}')` is an empty result.
            assertEquals(emptyList(), Book.byIds(emptyList()))
        }
    }

    test("batched links write every row and report one count per row") {
        rolledBack {
            val tolkien = Author.create("J.R.R. Tolkien")
            val fantasy = Genre.create("Fantasy")
            val adventure = Genre.create("Adventure")
            val hobbit = NewBook("The Hobbit", null, 1937).insert()
            val silmarillion = NewBook("The Silmarillion", null, 1977).insert()

            val authorCounts = linkAuthors(listOf(hobbit to tolkien, silmarillion to tolkien))
            val genreCounts = linkGenres(
                listOf(hobbit to fantasy, hobbit to adventure, silmarillion to fantasy),
            )

            // executeBatch returns one update count per bound row, in order.
            assertEquals(listOf(1, 1), authorCounts.toList())
            assertEquals(listOf(1, 1, 1), genreCounts.toList())

            assertEquals(listOf(tolkien.name), hobbit.authors().map { it.name })
            assertEquals(
                listOf(adventure.name, fantasy.name),
                hobbit.genres().map { it.name }.sorted(),
            )
            assertEquals(listOf(fantasy.name), silmarillion.genres().map { it.name })
        }
    }

    test("a year outside the range, or year 0, is refused by the database") {
        rolledBack {
            assertFailsWith<SQLException> { NewBook("Year zero", null, 0).insert() }
        }
    }
}

private data class RatingSummaryOf(val avgRating: Double?, val reviewCount: Long)
