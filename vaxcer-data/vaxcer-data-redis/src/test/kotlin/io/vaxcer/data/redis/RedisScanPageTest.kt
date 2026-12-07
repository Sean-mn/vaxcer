package io.vaxcer.data.redis

import io.lettuce.core.ScanCursor
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RedisScanPageTest {
    @Test
    fun `빈 중간 페이지에서도 커서를 보존하고 마지막 페이지의 값도 전달한다`() {
        val empty = ScanCursor("18446744073709551615", false).toScanPage(emptyList<String>())
        assertEquals("18446744073709551615", empty.nextCursor)
        val last = ScanCursor.FINISHED.toScanPage(listOf("key"))
        assertNull(last.nextCursor)
        assertEquals(listOf("key"), last.values)
    }
}
