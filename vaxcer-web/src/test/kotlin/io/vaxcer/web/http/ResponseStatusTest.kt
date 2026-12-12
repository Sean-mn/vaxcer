package io.vaxcer.web.http

import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.annotation.resolveStatus
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class ResponseStatusTest {
    @Test
    fun `when a standard status is selected by number or name then both resolve to the same status`() {
        for (status in StandardHttpStatus.entries - StandardHttpStatus.FROM_CODE) {
            assertSame(status.httpStatus, ResponseStatus(status.httpStatus.code).resolveStatus())
            assertSame(status.httpStatus, ResponseStatus(status = status).resolveStatus())
        }
        assertSame(HttpStatus.CREATED, ResponseStatus(status = StandardHttpStatus.CREATED).resolveStatus())
    }

    @Test
    fun `when a valid status code is unregistered then resolution preserves the code`() {
        assertEquals(599, ResponseStatus(code = 599).resolveStatus().code)
    }

    @Test
    fun `when a status declaration is ambiguous or invalid then resolution rejects it`() {
        assertFailsWith<IllegalArgumentException> { ResponseStatus().resolveStatus() }
        assertFailsWith<IllegalArgumentException> { ResponseStatus(204, StandardHttpStatus.OK).resolveStatus() }
        for (invalid in listOf(-1, 0, 99, 600)) {
            assertFailsWith<IllegalArgumentException> { ResponseStatus(invalid).resolveStatus() }
        }
    }
}
