package griffio.bookreviews.db

import java.sql.Connection
import java.util.concurrent.Executors
import javax.sql.DataSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** One virtual thread per transaction: blocking JDBC parks the virtual thread instead of a Netty call thread. */
private val virtualThreads: CoroutineDispatcher =
    Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()

/**
 * Opens transactions, and nothing else.
 *
 * Records never see this type. pgd generates extension functions on
 * [java.sql.Connection], so the connection a transaction borrows *is* the
 * context parameter every record operation takes — there is no generated
 * database type to keep out of signatures, and so no bridge interface worth
 * having. The transaction is explicit and lexical rather than bound to a
 * ThreadLocal, which is why nothing here has to warn callers off suspending.
 */
class Db(private val dataSource: DataSource) {

    /** Runs [body] in a transaction on the calling thread. */
    fun <R> transactionBlocking(body: context(Connection) () -> R): R =
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            try {
                body(connection).also { connection.commit() }
            } catch (throwable: Throwable) {
                // A failed rollback must not replace the failure that caused it.
                try {
                    connection.rollback()
                } catch (rollbackFailure: Throwable) {
                    throwable.addSuppressed(rollbackFailure)
                }
                throw throwable
            }
        }

    /** Runs [body] in a transaction on a virtual thread, so the caller's thread stays free. */
    suspend fun <R> transaction(body: context(Connection) () -> R): R =
        withContext(virtualThreads) { transactionBlocking(body) }
}

/** Establishes a context parameter for the given block. */
inline fun <C, R> context(with: C, block: context(C) () -> R): R = block(with)

/** Establishes two context parameters for the given block. */
inline fun <C1, C2, R> context(c1: C1, c2: C2, block: context(C1, C2) () -> R): R = block(c1, c2)
