package io.vaxcer.data

import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifySequence
import io.r2dbc.spi.Connection
import io.r2dbc.spi.ConnectionFactory
import io.r2dbc.spi.TransactionDefinition
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.reactive.asPublisher
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

class DatabaseClientTest {
    private val connection = mockk<Connection>()
    private val factory = mockk<ConnectionFactory>()
    private val database = mockk<Database> { every { connectionFactory } returns factory }
    private val client = DatabaseClient(database)

    @Nested
    @DisplayName("When the client opens the transaction")
    inner class ClientOwned {
        private val completed = emptyFlow<Void>().asPublisher()

        init {
            every { factory.create() } returns flowOf(connection).asPublisher()
            every { connection.beginTransaction(any<TransactionDefinition>()) } returns completed
            every { connection.commitTransaction() } returns completed
            every { connection.rollbackTransaction() } returns completed
            every { connection.close() } returns completed
        }

        @Test
        fun `it commits and closes only once after nested work succeeds`() = runBlocking {
            val result = client.transactional {
                client.transactional {
                    client.withConnection {
                        assertSame(connection, it)
                        "saved"
                    }
                }
            }

            assertEquals("saved", result)
            assertNull(client.currentTransactionConnection())
            verifySequence {
                factory.create()
                connection.beginTransaction(any<TransactionDefinition>())
                connection.commitTransaction()
                connection.close()
            }
        }

        @Test
        fun `it rolls back before closing when the block fails`() = runBlocking {
            val failure = IllegalStateException("Write failed")

            val thrown = assertFailsWith<IllegalStateException> { client.transactional { throw failure } }

            assertEquals(failure.message, thrown.message)
            verifySequence {
                connection.beginTransaction(any<TransactionDefinition>())
                connection.rollbackTransaction()
                connection.close()
            }
        }

        @Test
        fun `it rolls back and releases the connection on cancellation`() = runBlocking {
            val job = launch {
                client.transactional {
                    cancel()
                    awaitCancellation()
                }
            }

            job.join()
            assertTrue(job.isCancelled)
            verifySequence {
                connection.beginTransaction(any<TransactionDefinition>())
                connection.rollbackTransaction()
                connection.close()
            }
        }

        @Test
        fun `it reports both failures when commit and rollback fail`() = runBlocking {
            val commitFailure = SQLException("Commit failed", "40001")
            val rollbackFailure = SQLException("Rollback failed", "08003")
            every { connection.commitTransaction() } returns flow<Void> { throw commitFailure }.asPublisher()
            every { connection.rollbackTransaction() } returns flow<Void> { throw rollbackFailure }.asPublisher()

            val thrown = assertFailsWith<SQLException> { client.transactional { Unit } }

            assertSame(commitFailure, thrown)
            assertEquals(listOf(rollbackFailure), thrown.suppressed.toList())
            verifySequence {
                connection.beginTransaction(any<TransactionDefinition>())
                connection.commitTransaction()
                connection.rollbackTransaction()
                connection.close()
            }
        }
    }

    @Nested
    @DisplayName("When the caller supplies an active connection")
    inner class CallerOwned {
        @Test
        fun `it reuses the connection and leaves commit and close to the caller`() = runBlocking {
            client.withTransactionConnection(connection) {
                client.transactional { assertSame(connection, client.currentTransactionConnection()) }
            }

            assertNull(client.currentTransactionConnection())
            verify { listOf(factory, connection) wasNot Called }
        }

        @Test
        fun `it rejects a different connection and preserves the original binding`() = runBlocking {
            val other = mockk<Connection>()
            client.withTransactionConnection(connection) {
                assertFailsWith<IllegalStateException> {
                    client.withTransactionConnection(other) { fail("Unexpected transaction replacement") }
                }
                assertSame(connection, client.currentTransactionConnection())
            }
        }
    }
}
