package io.vaxcer.data.kafka.projection

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ProjectionCheckpointTest {
    @Test
    fun `the checkpoint advances from the record offset even for the first record or after a gap`() {
        assertEquals(43L, ProjectionCheckpoint("worker", null).after("worker", 42))
        val checkpoint = ProjectionCheckpoint("worker", 7)
        assertEquals(8L, checkpoint.after("worker", 7))
        assertEquals(11L, checkpoint.after("worker", 10))
        assertNull(checkpoint.after("worker", 6))
    }

    @Test
    fun `the previous owner cannot write after reassignment at any offset`() {
        val checkpoint = ProjectionCheckpoint("new-owner", 7)
        assertFailsWith<IllegalStateException> { checkpoint.after("old-owner", 6) }
        assertFailsWith<IllegalStateException> { checkpoint.after("old-owner", 9) }
    }
}
