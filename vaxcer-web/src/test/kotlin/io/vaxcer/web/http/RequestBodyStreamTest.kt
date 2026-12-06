package io.vaxcer.web.http

import io.vaxcer.web.error.ResponseStatusException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RequestBodyStreamTest {
    private class Body(override val contentLength: Long?, chunks: Flow<ByteArray>) :
        RequestBodyStream, Flow<ByteArray> by chunks

    @Test
    fun `본문이 한도와 같으면 청크를 순서대로 합친다`() = runTest {
        val body = Body(null, flowOf(byteArrayOf(1, 2), byteArrayOf(3)))
        assertContentEquals(byteArrayOf(1, 2, 3), body.readAll(maxBytes = 3))
    }

    @Test
    fun `Content-Length가 한도를 넘으면 본문을 읽기 전에 413을 반환한다`() = runTest {
        val body = Body(4, flow { error("본문을 읽었습니다") })
        val error = assertFailsWith<ResponseStatusException> { body.readAll(maxBytes = 3) }
        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, error.status)
    }

    @Test
    fun `길이를 모르면 누적 크기가 한도를 넘을 때 413을 반환한다`() = runTest {
        val body = Body(null, flowOf(byteArrayOf(1, 2), byteArrayOf(3, 4)))
        val error = assertFailsWith<ResponseStatusException> { body.readAll(maxBytes = 3) }
        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, error.status)
    }
}
