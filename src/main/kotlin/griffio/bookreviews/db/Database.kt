package griffio.bookreviews.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.sql.SQLException
import javax.sql.DataSource
import org.flywaydb.core.Flyway
import org.postgresql.util.PSQLException
import org.postgresql.util.PSQLState

fun createDataSource(url: String, user: String, password: String): HikariDataSource =
    HikariDataSource(HikariConfig().also {
        it.jdbcUrl = url
        it.username = user
        it.password = password
        it.maximumPoolSize = 8
    })

/**
 * Applies db/migrations. They reach the classpath at db/migration through a Copy
 * in the Gradle build, so this is the identical SQL that pgd described every
 * query against at build time.
 *
 * No baselineOnMigrate: pointed at a database that already has tables but no
 * Flyway history — someone else's database, or the SqlDelight original's —
 * Flyway refuses instead of quietly baselining and migrating on top.
 */
fun migrate(dataSource: DataSource) {
    Flyway.configure()
        .dataSource(dataSource)
        .locations("classpath:db/migration")
        .load()
        .migrate()
}

/**
 * The constraint or unique index a statement violated, when it failed with a
 * unique violation; null for any other failure.
 */
fun SQLException.violatedUniqueConstraint(): String? {
    val failure = this as? PSQLException ?: return null
    if (failure.sqlState != PSQLState.UNIQUE_VIOLATION.state) return null
    return failure.serverErrorMessage?.constraint
}
