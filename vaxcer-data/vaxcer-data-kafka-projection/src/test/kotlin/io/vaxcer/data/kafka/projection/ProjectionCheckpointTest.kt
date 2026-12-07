package io.vaxcer.data.kafka.projection

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ProjectionCheckpointTest {
    @Test
    fun `첫 레코드와 오프셋이 불연속인 레코드는 실제 위치에서 전진한다`() {
        assertEquals(43L, ProjectionCheckpoint("worker", null).after("worker", 42))
        val checkpoint = ProjectionCheckpoint("worker", 7)
        assertEquals(8L, checkpoint.after("worker", 7))
        assertEquals(11L, checkpoint.after("worker", 10))
        assertNull(checkpoint.after("worker", 6))
    }

    @Test
    fun `재할당 전 소유자는 저장 위치와 관계없이 쓸 수 없다`() {
        val checkpoint = ProjectionCheckpoint("new-owner", 7)
        assertFailsWith<IllegalStateException> { checkpoint.after("old-owner", 6) }
        assertFailsWith<IllegalStateException> { checkpoint.after("old-owner", 9) }
    }
}
