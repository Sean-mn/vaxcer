package io.vaxcer.web.http

import io.vaxcer.web.error.ResponseStatusException
import kotlinx.coroutines.flow.Flow
import java.io.ByteArrayOutputStream

/**
 * 받는 대로 흘러 들어오는 요청 본문. 스트리밍 본문을 받는 라우트에서만 있다.
 *
 * - 한 번만 수집할 수 있다.
 * - 수집이 느리면 서버가 소켓 읽기를 멈춰서 메모리에 쌓이는 양을 제한한다 (백프레셔).
 * - 다 읽지 않고 응답하면 남은 본문은 버리고 응답 뒤에 연결을 닫는다.
 * - 클라이언트가 중간에 끊으면 수집 중에 `IOException` 이 난다.
 */
public interface RequestBodyStream : Flow<ByteArray> {
    /** `Content-Length` 헤더 값. chunked 전송이면 null. */
    public val contentLength: Long?
}

/** 본문 전체를 모은다. [maxBytes] 를 넘으면 413. 작은 본문을 스트리밍 라우트에서 함께 받을 때 쓴다. */
public suspend fun RequestBodyStream.readAll(maxBytes: Long): ByteArray {
    contentLength?.let { if (it > maxBytes) throw ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "본문이 ${maxBytes}바이트를 넘습니다") }
    val out = ByteArrayOutputStream()
    collect { chunk ->
        if (out.size().toLong() + chunk.size > maxBytes) throw ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "본문이 ${maxBytes}바이트를 넘습니다")
        out.write(chunk)
    }
    return out.toByteArray()
}
