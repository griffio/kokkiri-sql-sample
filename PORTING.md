# Porting the book-review app from SqlDelight to pgd

This is [sqldelight-book-review-app](https://github.com/griffio/sqldelight-book-review-app)
with its data layer rebuilt on [pgd](../pg-describe) — a Postgres-only,
describe-based alternative to SqlDelight with no SQL grammar. Everything above
the data layer is the same application: same Ktor routes, same kotlinx.html
views, same HTMX, same Active Record pattern on Kotlin 2.4 context parameters.

The point was to find out what actually differs. This file records it.

## Result

The port works. `./gradlew test` ran 29 tests green at the end of the port (57
now, see [After the port](#after-the-port-fixing-what-review-found)),
`./gradlew e2eTest` drives the real app in Chromium, and neither needs Docker.

Sizes as ported, before the follow-up work:

| | SqlDelight | pgd |
|---|---|---|
| Hand-written Kotlin | 1444 lines | 1520 lines |
| SQL you write | 232 lines (`.sq` + `.sqm`) | 268 lines (`queries/` + `migrations/`) |
| Generated Kotlin | not committed | not committed (1260 lines) |
| Build + catalogue | 178 lines | 169 lines |
| Data-layer dependencies | sqldelight-jdbc-driver, postgresql-dialect, sqldelight-pgcrypto | postgresql JDBC |
| Docker required for tests | yes | no |

The application is the same size. What changed is underneath it.

## What did not change

Worth stating first, because it is most of the app. (This describes the port
itself; the follow-up in [After the port](#after-the-port-fixing-what-review-found)
then changed several of these files on purpose.)

- **All four route files, `Sessions.kt`, `StatusPages.kt`** — byte-identical.
- **`Layout.kt`, `AuthViews.kt`, `ReviewViews.kt`** — byte-identical.
- **`validation/Validate.kt`, `records/CurrentUser.kt`** — byte-identical.
- **`UnitTests.kt`** — byte-identical.
- **The four service classes** — one deleted import each (`transaction` moved
  from an extension function onto `Db`). All business logic, every sealed
  outcome, every `return@transaction`: untouched.
- **The Playwright journey** — three deletions, all of the Docker guard. Every
  selector still matches, because the views it drives never changed.

`BookViews.kt` and `RecommendationViews.kt` changed on four lines, and `Main.kt`
on two. That is the entire blast radius above the data layer.

## The build

Deleted: the `app.cash.sqldelight` plugin, its `databases { }` block,
`deriveSchemaFromMigrations`, `migrationOutputDirectory`, the
`generateMainBookReviewsMigrations` task wiring, the PostgreSQL dialect, and the
`io.github.griffio:sqldelight-pgcrypto` module.

Added: `id("io.pgdescribe")` with no version, resolved through a composite build
(`includeBuild("../pg-describe")` in `pluginManagement`), because pgd is not
published anywhere yet. `pgdGenerate` writes into `build/generated/pgd/kotlin`
and puts it on the main source set, so `compileKotlin` depends on it; `pgdCheck`
joins the `check` lifecycle by itself.

This records the original port setup. The current build uses the pgd v0.2.2 CLI
through Gradle `Exec` tasks; see the setup instructions in [README.md](README.md).

Migrations are now plain `.sql`, so a five-line `Copy` puts them on the
classpath at `db/migration` where Flyway already looked. The `.sqm` → generated
`.sql` → `migrationOutputDirectory` pipeline is gone; there is one copy of the
DDL and Flyway and pgd both read it.

## Findings

### 1. One edit made the migration valid SQL

The `.sqm` needed exactly one change:

```diff
-rating NUMERIC(2, 1) AS griffio.bookreviews.records.Rating NOT NULL CHECK (...)
+rating NUMERIC(2, 1) NOT NULL CHECK (...)
```

`CREATE EXTENSION pgcrypto`, the `plpgsql` trigger function, the partial unique
index — all applied untouched. SqlDelight's column-type annotation was the only
thing in the file that was not SQL, which is a fair summary of the difference
between the two tools.

### 2. pgcrypto needs no dialect module

`CRYPT($2::text, password_hash)` and `GEN_SALT('bf')` check clean with nothing
installed. Under SqlDelight this required a third-party grammar module so the
compiler would recognise the functions. pgd asks Postgres, and Postgres knows
its own extensions. One dependency deleted, no grammar to maintain.

### 3. Parameters are always non-null, and there is no override

This is the sharpest edge found. pgd types result columns with real nullability
but types every *parameter* non-null, and `-- nullable:` cannot reach a
parameter — it is `PGD1007`, "not one of its result columns".

Three columns in this schema are nullable-on-write, so they go through `NULLIF`:

```sql
VALUES ($1::bigint, $2::bigint, $3::numeric, NULLIF($4::text, ''))
```

For `reviews.body` and `books.description` this is arguably better than what it
replaced — a blank textarea now stores NULL rather than an empty string, which
is what the column means. For `books.published_year` (`NULLIF($3::bigint, 0)`)
it is frankly a sentinel.

The consequence worth flagging: **the old `-1` filter sentinel survives the
port, and the explanation for it in the original repository's
[ARCHITECTURE.md](https://github.com/griffio/sqldelight-book-review-app) is now
wrong.** It was documented as a SqlDelight defect — SqlDelight renders `column = :nullableParam`
as `column IS ?`, which PostgreSQL rejects. Under pgd the honest form
(`$1::bigint IS NULL OR ...`) checks clean, but it can never fire, because no
null can be bound to `$1`. Same workaround, different cause.

**Since resolved in pgd:** `-- params: genreId?` makes a parameter nullable. The
sentinels and every `NULLIF` are gone; `BookSummaries` reads
`$1::bigint IS NULL OR ...` and the Kotlin passes `null`. See
[After the port](#after-the-port-fixing-what-review-found).

### 4. `precise` nullability crashed on aggregates — found here, fixed upstream

`nullability = "precise"` threw a bare `NullPointerException` on any result
column that is not a plain base-column reference, unless an override happened to
name it. 4 of this app's 25 queries crashed as written and 3 more were one
deleted line away.

The cause was a null base relation reaching `TreeSet.contains(null)`, which
throws by contract. It hid because every unit test built the fact set with
`setOf` (a `LinkedHashSet`, which tolerates null) and because the whole path is
unreachable on JDK 17. Fixed in `Nullability.resolve` with four regression
tests; full record in
[docs/pgd-precise-mode-npe.md](docs/pgd-precise-mode-npe.md).

`db/pgd.toml` now pins `precise`. It must be pinned either way — under `auto`
the generated types depend on whether libpg_query is loadable on the machine
that ran `generate`, which is not acceptable for a shared repo.

The cost of pinning it is a JDK floor. `pgdCheck`/`pgdGenerate` run inside the
Gradle daemon, so it is the *daemon's* JVM that needs FFM, not the Kotlin
toolchain; on a machine whose default `java` is 17 the build fails with a clear
`PGD5002`. `gradle/gradle-daemon-jvm.properties` pins the daemon to 25, which
Gradle resolves by auto-detection with no absolute path in the repo.

### 5. Precise nullability removed 6 of 15 hand-asserted overrides

Conservative mode demotes every column in any statement containing an outer
join, so `BookSummaries` typed `book_id` and `title` nullable despite their
coming straight from `books`. That needed 15 `-- notnull:` column names across 7
queries — hand-asserted facts the compiler cannot check, which is exactly the
kind of claim this tool exists to eliminate.

Under `precise`, `book_id` and `title` are *proved* non-null in `BookSummaries`,
`RecommendForUser` and `TopRatedBooks` — including through the `candidates` CTE
— and those 6 overrides are gone. What remains is 9 names across 7 queries:

```
BookSummaries      -- notnull: review_count
BookRatingSummary  -- notnull: review_count
CountBooks         -- notnull: count
RecommendForUser   -- notnull: shared_genres, shared_authors, score
TopRatedBooks      -- notnull: review_count
UsernameExists     -- notnull: exists
EmailExists        -- notnull: exists
```

Every one is an aggregate or an `EXISTS`. Both are non-null by definition in
SQL, so a rule keyed on the function rather than on the base relation would
remove the remaining nine — a feature request rather than a bug.

**Since built:** pgd's `precise` mode now proves those expressions non-null —
including `score`, which is arithmetic over two CTE columns that are each a
`(SELECT COUNT(*) ...)` — and all nine overrides are deleted. No query in this
project has a `-- notnull:` line.

### 6. pgd found a latent bug SqlDelight had typed away

`STRING_AGG` over a book with no authors returns NULL. SqlDelight typed
`author_names` and `genre_names` as non-null `String`; pgd types them `String?`.

pgd is right. Under SqlDelight, a book with no authors or no genres would have
thrown inside the generated mapper, and `RecommendationViews.kt` would have
interpolated the literal string `null` into the page. It never fired only
because every seeded book happens to have both.

Making the fields nullable broke compilation at **four call sites**, which is
the whole argument for the approach — the compiler walked me to each one:

```
BookViews.kt:96             book.genreNames.split(", ")
RecommendationViews.kt:19   +item.authorNames
RecommendationViews.kt:29   +item.genreNames
RecommendationViews.kt:40   "… · ${item.genreNames}"
```

There is a test for it now. The follow-up went one step further: the names are
`ARRAY(SELECT name ... ORDER BY name)`, which is ordered, empty rather than NULL
for a book with no authors, and cannot be split on a comma inside a name, which
`BookViews.kt`'s `split(", ")` would have. pgd proves `ARRAY(...)` non-null, so
the fields are `List<String?>` — the element stays nullable, because any
Postgres array may hold a NULL and pgd does not look inside the subquery.

### 7. `score` was narrowed to `Int` and is a `bigint`

`(shared_genres + shared_authors * 2)` is a sum of `COUNT(*)`s, so Postgres
returns `bigint`. SqlDelight typed it `Int`; pgd says `Long`. The record widened.
Nothing else in the app reads it, so this one was free.

### 8. The mapper overload replaced the column adapter, and cost seven lines

pgd has no `ColumnAdapter`. `rating` is `NUMERIC`, so it arrives as `BigDecimal`
and the `Rating` value class is rebuilt in a hand-written mapper function passed
to the generated query:

```kotlin
private fun toReview(
    reviewId: ReviewsReviewId, bookId: BooksBookId, userId: UsersUserId, rating: BigDecimal,
    body: String?, createdAt: OffsetDateTime, updatedAt: OffsetDateTime,
): Review = Review(reviewId, bookId, userId, Rating.of(rating), body, createdAt, updatedAt)
```

Only **two** such functions were needed in the whole app, both for `Rating`.
Every other record maps with a bare constructor reference — `::User`, `::Book`,
`::Author`, `::Genre`, `::BookSummary`, `::RatingSummary`, `::RecommendedBook`,
`::TopRatedBook` — because the generated mapper's parameter types line up
positionally with the record.

The difference from `Reviews.Adapter(RatingAdapter)` is where the failure lands.
The adapter was injected at database construction and checked nowhere; the
mapper is a function type, so adding a column or demoting one to nullable stops
`toReview` compiling at the call site.

### 9. Transactions got simpler, and lost a caveat

SqlDelight's version binds the transaction to a ThreadLocal, which forced this
comment onto `Db.kt`:

> the JDBC driver binds the transaction and its connection to a ThreadLocal, so
> `body` must stay blocking — no suspension.

pgd generates extension functions on `java.sql.Connection`, so the connection is
passed explicitly and the transaction is lexical:

```kotlin
class Db(private val dataSource: DataSource) {
    fun <R> transactionBlocking(body: context(Connection) () -> R): R =
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            try { body(connection).also { connection.commit() } }
            catch (throwable: Throwable) { connection.rollback(); throw throwable }
        }

    suspend fun <R> transaction(body: context(Connection) () -> R): R =
        withContext(virtualThreads) { transactionBlocking(body) }
}
```

There is no invariant left for a caller to violate. The `Db` interface and its
`DatabaseDb` implementation are deleted: with no generated database type to keep
out of signatures, the bridge interface had nothing left to do, and the context
parameter is now `java.sql.Connection` — a JDK type.

The KEEP-0367 showcase is unaffected. `RecommendationService` still nests
`context(me)` inside the transaction so records see
`context(Connection, CurrentUser)`, and `Seed.kt` proved that a local function
declared inside a transaction lambda inherits the implicit context parameter.

### 10. Comment placement in query files has rules

Prose in the directive block is absorbed into the statement text and shipped to
Postgres inside the prepared statement. Prose *between* two statements attaches
to the **preceding** one — `CountBooks` silently swallowed `InsertBook`'s
comment and carried it in its SQL. Only a comment at the very top of a file, or
inside the directive block, behaves predictably. This project puts per-query
prose in the directive block, since that is the only position that works
regardless of where the statement sits.

**Since fixed in pgd:** prose in the directive block, and a comment block
directly above a header, is now the query's documentation. It becomes the
generated function's KDoc and is no longer sent to Postgres, and a directive
written after it is still read — before, it silently became an SQL comment.

### 11. Tests no longer need Docker

The suite was Testcontainers; it is now Zonky embedded Postgres — the same
binaries pgd runs. `TestDatabase.kt` gives each suite its own `CREATE DATABASE`
on one postmaster, so suites cannot skew each other. `dockerAvailable` and its
self-skipping tests are gone, along with the README caveats about them.

### 12. The seed links its catalogue in two JDBC batches

SqlDelight has no batching directive; the original inserted one link row per
statement. `-- batch` on `LinkAuthor` and `LinkGenre` generates a second entry
point beside the single-row one — `linkGenreBatch(rows: Iterable<LinkGenreParams>)`
— that binds every row into one `PreparedStatement` and calls `executeBatch()`.
The seed's 36 link statements became 2 round trips.

The constraint is JDBC's, not pgd's, and it decides where batching can be used:
only statements with no result set can be batched, so the directive is rejected
on `:one`, `:many` and `:exactlyone` at build time. That is why the books
themselves still insert one at a time — `InsertBook` is `:exactlyone` because
the seed needs the generated `book_id` back to build the link pairs. A link
table, an `INSERT` wanting nothing in return, is exactly the shape that batches.

One pgjdbc detail the codegen cannot hide: `executeBatch()` returns one update
count per row, but `reWriteBatchedInserts=true` on the JDBC URL makes pgjdbc
collapse single-row inserts into one multi-row statement and return
`SUCCESS_NO_INFO` instead. Faster, and worth having, but not if anything
branches on the counts.

### 13. `IN` with a collection is an array parameter, not an expanded statement

SqlDelight rewrites `IN ?` at runtime, turning a bound collection into
`IN (?, ?, ?)` with one placeholder per element. pgd cannot do that and does not
need to. `BooksByIds` binds one `bigint[]`:

```sql
SELECT ... FROM books WHERE book_id = ANY($1::bigint[]) ORDER BY title ASC;
```

```kotlin
fun Connection.booksByIds(bookIds: List<Long?>): List<BooksByIdsRow>  // setArray, one parameter
```

`= ANY(array)` is not a workaround for the missing feature — it is the form
Postgres uses internally. `EXPLAIN` on `WHERE book_id IN (1,2,3)` reports
`Index Cond: (book_id = ANY ('{1,2,3}'::bigint[]))`; the parser rewrites the
list into an array before planning either way. Writing it directly costs nothing
and buys three things expansion cannot: one statement text regardless of list
length (so one cached plan, and pgjdbc's server-side prepare threshold is
actually reachable), no collision with the wire protocol's 65535-parameter
`Bind` limit, and a valid empty list — `IN ()` is a syntax error in Postgres,
`= ANY('{}')` is an empty result. `Book.byIds(emptyList())` is a test for that.

Expansion is also structurally impossible here, which is why its absence is not
a gap: pgd describes every statement against a real server at build time, and a
statement whose text is assembled at runtime has nothing to describe.

The element type is `List<Long?>`, since a Postgres array may hold NULL in any
slot. `List` is covariant, so callers still pass a plain `List<Long>`.

## Query naming

pgd names are unique across the project and become function names, so
per-file lowercase names had to be globalised: `bookQueries.byId` → `BookById`,
`reviewQueries.insert` → `InsertReview`. Cardinality moved from the call site
into the file — `executeAsOne()` became the `:exactlyone` tag — which is a real
improvement: the throw is declared next to the SQL rather than chosen by
whichever caller wrote `executeAsOne` that day.

## Running it

```sh
./gradlew pgdCheck      # verify every query against the migrations
./gradlew pgdGenerate   # and write the Kotlin
./gradlew test          # 57 tests (+ the e2e placeholder), no Docker
./gradlew e2eTest       # Playwright journey
./gradlew run           # needs a PostgreSQL on localhost:5432
```

## After the port: fixing what review found

A review of the finished port found defects — most inherited unchanged from the
SqlDelight original, a few introduced or left by the port — and gaps in pgd that
the port had worked around. All of them were fixed, in both repositories.

### In pgd

Recorded in `../pg-describe/docs/PLAN.md` §22. Briefly:

- **Nullable parameters**, `-- params: genreId?`. Typed `Long?` for a scalar, or
  the key's value class (`GenresGenreId?`), and bound as a typed NULL. Removed
  the `-1` and `0` sentinels and every `NULLIF`.
- **Never-NULL expressions proven** under `precise`: `count`, `EXISTS`,
  `ARRAY(...)`, ungrouped count subqueries, `COALESCE` with a non-null argument,
  arithmetic over those, and CTE or subquery columns carrying them. Removed the
  last nine `-- notnull:` overrides.
- **Query prose is KDoc**, not statement text (finding 10).
- **The summary names the nullability mode**, so `./gradlew pgdCheck` prints
  `Nullability: precise, proved with libpg_query.` instead of leaving it to an
  INFO log.

Not done in 0.2.1, now done in 0.2.2: pgd's mapper is positional, so swapping
two same-typed key columns in a query — `review_id, book_id, user_id`, all
`Long` — still compiled against `::Review`. Each single-column primary key now
gets a schema-derived value class (`ReviewsReviewId`, `BooksBookId`,
`UsersUserId`) used by direct result columns, foreign keys, and parameters named
with `-- key-param:`, so that swap is a compile error too. The app carries the
wrappers in its records and unwraps them only at the JDBC, URL and session
boundaries.

### In the app

- **Recommendations sorted unrated books first.** `AVG(...) DESC` puts NULL
  first in Postgres, so within a score a book nobody had rated outranked a
  5-star one. Now `DESC NULLS LAST`, with a title tiebreaker; `TopRatedBooks`
  also gained tiebreakers so its `LIMIT` cut is deterministic.
- **Races became 500s.** Submitting a review was find-then-insert and lost to a
  double-click on `UNIQUE (book_id, user_id)`; it is now one
  `INSERT ... ON CONFLICT DO UPDATE` (`SaveReview`). Registration maps a unique
  violation on either index to `UsernameTaken`/`EmailTaken`. Both have
  concurrent tests.
- **Passwords.** bcrypt cost 12 instead of the default 6. Passwords over 72
  bytes, which bcrypt silently truncates, are refused. `AuthenticateUser` always
  returns one row and always runs one `CRYPT` — against a fresh salt of the same
  cost when the username does not exist — so response time no longer reveals
  which usernames are registered. A test pins that.
- **Usernames are case-insensitive**, like emails: `V002` replaces the unique
  constraint with a unique index on `LOWER(username)`.
- **Sessions.** No default secret: without `SESSION_SECRET` the process signs
  with a random key, and a secret under 32 characters is refused. Sessions carry
  `issuedAt` and expire after 7 days on the server, the cookie gets `Max-Age`
  and an opt-in `Secure`, and protected routes check the user still exists
  under the same name.
- **`Db.transactionBlocking`** keeps the original failure when `rollback()`
  also throws, as a suppressed exception.
- **Names** are ordered arrays, not comma-joined strings (finding 6).
- **Ratings** format with `Locale.ROOT`, not the JVM's locale.
- **Schema.** `V002` also drops the redundant `reviews_book` index, makes
  `published_year` an `INTEGER` with a range check that excludes year 0, and adds
  a generated `tsvector` column with a GIN index. Flyway no longer
  `baselineOnMigrate`s.
- **Extensions.** Full-text search over title, description and author name
  (live, through a debounced HTMX trigger), sorting moved into SQL, and
  pagination with `hx-push-url` so back and reload work.
- **Tests.** Record tests run in rolled-back transactions. New coverage for
  HTMX headers (retarget, `HX-Redirect`, out-of-band swaps), register and logout
  over HTTP, stale sessions, concurrency, recommendation order, search and
  paging. 29 tests became 57.
- **Leftovers.** The stale `pgd.toml` comment, the SqlDelight logger in
  `logback.xml`, and a copied, outdated `pgd/` command-line install are gone.

The hand-written records still duplicate the generated row classes field for
field. That is deliberate: the Active Record verbs hang off each record's
`companion object` (`Book.Companion.byId`), and a `typealias` to a generated
class has no companion to extend.
