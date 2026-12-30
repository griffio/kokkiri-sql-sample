# Book Reviews — pgd, with Kotlin Context Parameters

A sample book-review site: the same application as
[sqldelight-book-review-app](https://github.com/griffio/sqldelight-book-review-app),
with its data layer rebuilt on **[pgd](https://github.com/griffio/kokkiri-sql)** (Kokkiri SQL) instead
of SqlDelight. pgd has no SQL grammar — your migrations are applied to a real
PostgreSQL and every query is described by the server itself, so whatever
Postgres accepts is what the build accepts.

It still showcases **Kotlin 2.4.0 stable context parameters**
([KEEP-0367](https://github.com/Kotlin/KEEP/blob/main/proposals/KEEP-0367-context-parameters.md))
through an Active Record pattern — data classes own the verbs, the database
rides along as an implicit context parameter. What changed is what the context
parameter *is*: pgd generates extension functions on `java.sql.Connection`, so
the connection a transaction borrows is the context, and the bridge interface
SqlDelight needed is gone.

```kotlin
context(connection: Connection)
fun Review.insert(): Review =
    connection.insertReview(bookId, userId, rating.toNumeric(), body.orEmpty(), ::toReview)

// call site — the Connection is threaded by the compiler:
db.transaction {
    Review(bookId = 1, userId = me.userId, rating = Rating(4.5), body = "Great").insert()
}
```

**[PORTING.md](PORTING.md) is the interesting file** — what differed, what broke,
the two bugs the port surfaced, and the four pgd features it led to.

Stack: Ktor 3.5.1 · pgd · Flyway · kotlinx.html + HTMX 1.9.12 (server-rendered,
no JS build) · TestBalloon · embedded PostgreSQL · Playwright.

## The db/ directory

`db/` is the whole schema truth:

```
db/
  migrations/V001__initial.sql   plain SQL, Flyway naming — read by both pgd and Flyway
  migrations/V002__...sql        case-insensitive usernames, year as integer, full-text search
  queries/*.sql                  27 named statements, native $1 placeholders
  pgd.toml                       package, nullability mode
  schema.md, schema.json         generated snapshot of the current schema
```

Queries keep native `$1` placeholders, so any file in `queries/` pastes straight
into `psql`:

```sql
-- name: BookRatingSummary :exactlyone
-- params: bookId
-- key-param: bookId = books.book_id
SELECT AVG(r.rating::FLOAT8) AS avg_rating, COUNT(r.review_id) AS review_count
FROM reviews r
WHERE r.book_id = $1::bigint;
```

`pgdGenerate` turns that into a `Connection.bookRatingSummary(bookId: BooksBookId)`
returning a non-null row — `avgRating: Double?`, and `reviewCount: Long`
because `COUNT` cannot be NULL, which pgd proves rather than being told — plus a
mapper overload for building your own class. A key parameter written `genreId?`
is a `GenresGenreId?` that binds SQL NULL, so optional filters need no sentinel;
an ordinary scalar parameter stays a plain `Long?`. Comment lines under the
header become the function's KDoc and are not sent to Postgres.
A wrong column name is a build failure:

```
db/queries/users.sql:3:17: error [PGD1001] UserById: column "usernme" does not exist
  hint:   Perhaps you meant to reference the column "users.username".
```

## Running

Requires **JDK 25** and PostgreSQL for running the app. The `pgd` v0.2.2 CLI's
`precise` nullability mode uses libpg_query through Java's FFM API; Gradle runs
the CLI with the daemon's JDK. The release archive includes the native parser.
Gradle downloads the pinned release on first use, checks its SHA-256, and
unpacks it under `.gradle/pgd/0.2.2/` in this project.
The archive is about 115 MB, so the first `pgdCheck` or `pgdGenerate` needs
network access. The project-local cache is ignored by Git and survives `clean`.

To use an already installed CLI instead, set `PGD_CLI=/path/to/pgd` or pass
`-PpgdCli=/path/to/pgd`; that override skips the project-local download.

Database defaults: `jdbc:postgresql://localhost:5432/book-reviews`, user
`postgres`, empty password — override with `DATABASE_URL`, `DATABASE_USER`,
`DATABASE_PASSWORD` and `PORT`.

Sessions are signed with `SESSION_SECRET`, which must be at least 32
characters. Without it the app signs with a random key per process and logs a
warning: logins work but end on restart, and there is no default key in the
source to forget to change. Logins last 7 days, enforced on the server. Set
`COOKIE_SECURE=true` when serving over HTTPS; Ktor refuses a Secure cookie on
plain HTTP, so leave it unset locally.

```sh
createdb book-reviews
./gradlew run          # migrates (Flyway) and seeds automatically, serves on :8080
```

Log in as `demo` / `password123` (also `alice`, `bob`), or register an account.

If the SqlDelight original has already migrated a `book-reviews` database on the
same server, use a different one — the two `V001`s are different files, so Flyway
rejects the checksum. Flyway also refuses a database that has tables but no
migration history, rather than baselining over it:

```sh
createdb book-reviews-pgd
DATABASE_URL=jdbc:postgresql://localhost:5432/book-reviews-pgd ./gradlew run
```

The Gradle plugin is not published, so this project runs the released CLI from
Gradle `Exec` tasks. `pgdCheck` calls `pgd check --dir db`; `pgdGenerate` calls
`pgd generate --dir db --out build/generated/pgd/kotlin`. The generated Kotlin
directory is part of the main source set, and `check` depends on `pgdCheck`.

```sh
./gradlew pgdCheck     # verify every query against the migrations
./gradlew pgdGenerate  # and write Kotlin into build/generated/pgd/kotlin
```

`compileKotlin` depends on `pgdGenerate` and `check` depends on `pgdCheck`, so
both usually run on their own.

## Tests

```sh
./gradlew test         # 57 tests: unit, record, service and HTTP (plus a placeholder for the e2e suite)
./gradlew e2eTest      # Playwright browser journey, including live search
```

Record tests each run in a transaction that is rolled back, so they never see
each other's rows.

**Neither needs Docker.** Tests run against Zonky embedded PostgreSQL — the same
binaries pgd uses — with a separate database per suite.
