package griffio.bookreviews.services

import griffio.bookreviews.db.Db
import griffio.bookreviews.db.gen.UsersUserId
import griffio.bookreviews.records.Author
import griffio.bookreviews.records.Book
import griffio.bookreviews.records.Genre
import griffio.bookreviews.records.NewBook
import griffio.bookreviews.records.NewUser
import griffio.bookreviews.records.Rating
import griffio.bookreviews.records.Review
import griffio.bookreviews.records.count
import griffio.bookreviews.records.create
import griffio.bookreviews.records.insert
import griffio.bookreviews.records.linkAuthors
import griffio.bookreviews.records.linkGenres

/** Inserts a browsable sample catalogue on first start. Idempotent: skipped when books exist. */
fun seed(db: Db) = db.transactionBlocking {
    if (Book.count() > 0L) return@transactionBlocking

    val genres = listOf(
        "Science Fiction", "Fantasy", "Classic", "Dystopian",
        "Romance", "Mystery", "Horror", "Adventure",
    ).associateWith { Genre.create(it) }

    val authors = listOf(
        "Ursula K. Le Guin", "Frank Herbert", "J.R.R. Tolkien", "George Orwell",
        "Jane Austen", "Agatha Christie", "Mary Shelley", "Aldous Huxley",
    ).associateWith { Author.create(it) }

    data class SeedBook(val title: String, val year: Int, val author: String, val bookGenres: List<String>, val blurb: String)

    val catalogue = listOf(
        SeedBook("The Left Hand of Darkness", 1969, "Ursula K. Le Guin", listOf("Science Fiction", "Classic"), "An envoy to a wintry world confronts a society without fixed gender."),
        SeedBook("The Dispossessed", 1974, "Ursula K. Le Guin", listOf("Science Fiction"), "A physicist travels between an anarchist moon and its capitalist planet."),
        SeedBook("Dune", 1965, "Frank Herbert", listOf("Science Fiction", "Adventure"), "A desert planet, a precious spice, and the boy who becomes a prophet."),
        SeedBook("The Hobbit", 1937, "J.R.R. Tolkien", listOf("Fantasy", "Adventure"), "Bilbo Baggins is swept into a quest to reclaim a dwarven kingdom."),
        SeedBook("The Fellowship of the Ring", 1954, "J.R.R. Tolkien", listOf("Fantasy", "Adventure"), "Nine companions set out to destroy the One Ring."),
        SeedBook("1984", 1949, "George Orwell", listOf("Dystopian", "Classic"), "Winston Smith rebels against a regime that watches everything."),
        SeedBook("Animal Farm", 1945, "George Orwell", listOf("Dystopian", "Classic"), "The animals of Manor Farm stage a revolution."),
        SeedBook("Pride and Prejudice", 1813, "Jane Austen", listOf("Romance", "Classic"), "Elizabeth Bennet and Mr Darcy misjudge each other splendidly."),
        SeedBook("Emma", 1815, "Jane Austen", listOf("Romance", "Classic"), "A well-meaning matchmaker discovers her own heart last."),
        SeedBook("Murder on the Orient Express", 1934, "Agatha Christie", listOf("Mystery"), "Hercule Poirot investigates a murder aboard a snowbound train."),
        SeedBook("And Then There Were None", 1939, "Agatha Christie", listOf("Mystery"), "Ten strangers on an island, and a nursery rhyme that keeps coming true."),
        SeedBook("Frankenstein", 1818, "Mary Shelley", listOf("Horror", "Classic"), "A scientist animates a creature and abandons it to the world."),
        SeedBook("Brave New World", 1932, "Aldous Huxley", listOf("Dystopian", "Classic"), "Happiness is engineered, and one man wants out."),
    )

    val books = catalogue.associate { entry ->
        entry.title to NewBook(entry.title, entry.blurb, entry.year).insert()
    }

    // The link tables go in two batches rather than a statement per link, which
    // turns 36 round trips into 2. A link row is the shape JDBC can batch: an
    // INSERT with no RETURNING. The books above still insert one at a time
    // because the seed needs each generated book_id back to build these pairs.
    linkAuthors(catalogue.map { books.getValue(it.title) to authors.getValue(it.author) })
    linkGenres(
        catalogue.flatMap { entry ->
            entry.bookGenres.map { books.getValue(entry.title) to genres.getValue(it) }
        },
    )

    val demo = NewUser("demo", "demo@example.com", "password123").insert()
    val alice = NewUser("alice", "alice@example.com", "password123").insert()
    val bob = NewUser("bob", "bob@example.com", "password123").insert()

    fun review(userId: UsersUserId, title: String, rating: Double, body: String? = null) {
        Review(bookId = books.getValue(title).id, userId = userId, rating = Rating(rating), body = body).insert()
    }

    review(demo.id, "Dune", 4.5, "Sandworms. Enough said.")
    review(demo.id, "The Hobbit", 5.0, "The most comfortable adventure ever written.")
    review(alice.id, "Dune", 5.0, "Epic in every sense.")
    review(alice.id, "The Left Hand of Darkness", 4.5, "Changed how I think about stories.")
    review(alice.id, "The Fellowship of the Ring", 4.5)
    review(alice.id, "1984", 4.0, "Bleak and brilliant.")
    review(alice.id, "Murder on the Orient Express", 3.5)
    review(bob.id, "The Dispossessed", 4.5, "The best kind of thought experiment.")
    review(bob.id, "The Fellowship of the Ring", 5.0, "The gold standard of fantasy.")
    review(bob.id, "Brave New World", 4.0)
    review(bob.id, "Pride and Prejudice", 3.5, "Wittier than expected.")
    review(bob.id, "Frankenstein", 4.0)
}
