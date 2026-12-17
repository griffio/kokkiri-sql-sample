package griffio.bookreviews

import griffio.bookreviews.db.Db
import griffio.bookreviews.db.migrate
import griffio.bookreviews.services.seed
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import java.sql.Connection
import javax.sql.DataSource

/**
 * One embedded PostgreSQL per test JVM — the same Zonky binaries pgd itself
 * runs, so `./gradlew test` needs no Docker daemon.
 */
private val postgres: EmbeddedPostgres by lazy { EmbeddedPostgres.builder().start() }

/** A migrated, empty database of its own, so suites cannot see each other's rows. */
private fun createDatabase(name: String): DataSource {
    postgres.postgresDatabase.connection.use { connection ->
        connection.createStatement().use { it.execute("CREATE DATABASE $name") }
    }
    return postgres.getDatabase("postgres", name).also { migrate(it) }
}

fun freshDatabase(name: String): Db = Db(createDatabase(name))

/** Empty: the record suite inserts exactly what it asserts on. */
private val recordsDataSource: DataSource by lazy { createDatabase("records") }

/**
 * Runs [body] in a transaction that is always rolled back, so record tests
 * never see each other's rows and need no unique-name bookkeeping.
 */
fun <R> rolledBack(body: context(Connection) () -> R): R =
    recordsDataSource.connection.use { connection ->
        connection.autoCommit = false
        try {
            body(connection)
        } finally {
            connection.rollback()
        }
    }

/** Seeded with the production catalogue, as the running app would be. */
val seededDb: Db by lazy { freshDatabase("services").also { seed(it) } }

/** A third seeded database, so HTTP tests are not disturbed by the service suite. */
val routesDb: Db by lazy { freshDatabase("routes").also { seed(it) } }

/** Seeded database for the Playwright journey, which runs in its own JVM. */
val e2eDb: Db by lazy { freshDatabase("e2e").also { seed(it) } }
