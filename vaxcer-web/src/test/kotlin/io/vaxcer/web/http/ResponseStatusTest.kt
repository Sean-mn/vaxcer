package io.vaxcer.web.http

import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.annotation.resolveStatus
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class ResponseStatusTest {
    @Test
    fun `표준 상태와 숫자는 같은 응답 상태를 가리킨다`() {
        for (status in StandardHttpStatus.entries - StandardHttpStatus.FROM_CODE) {
            assertSame(status.httpStatus, ResponseStatus(status.httpStatus.code).resolveStatus())
            assertSame(status.httpStatus, ResponseStatus(status = status).resolveStatus())
        }
        assertSame(HttpStatus.CREATED, ResponseStatus(status = StandardHttpStatus.CREATED).resolveStatus())
    }

    @Test
    fun `미등록 상태는 숫자를 유지한다`() {
        assertEquals(599, ResponseStatus(code = 599).resolveStatus().code)
    }

    @Test
    fun `상태가 없거나 중복되거나 범위를 벗어나면 실패한다`() {
        assertFailsWith<IllegalArgumentException> { ResponseStatus().resolveStatus() }
        assertFailsWith<IllegalArgumentException> { ResponseStatus(204, StandardHttpStatus.OK).resolveStatus() }
        for (invalid in listOf(-1, 0, 99, 600)) {
            assertFailsWith<IllegalArgumentException> { ResponseStatus(invalid).resolveStatus() }
        }
    }
}
