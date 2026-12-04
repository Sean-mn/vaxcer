package io.vaxcer.web.routing

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * 경로 세그먼트용 퍼센트 디코더.
 *
 * URLDecoder 와 달리 '+' 를 공백으로 바꾸지 않는다. 경로는 세그먼트로 나눈 뒤 디코딩하므로
 * `%2F` 가 경로 구분자로 해석되지 않는다.
 */
internal object PathDecoder {
    fun decode(segment: String): String {
        if ('%' !in segment) return segment
        val out = ByteArrayOutputStream(segment.length)
        var i = 0
        while (i < segment.length) {
            val c = segment[i]
            if (c == '%') {
                if (i + 2 >= segment.length) throw InvalidPathException("잘못된 퍼센트 인코딩: '$segment'")
                val hi = Character.digit(segment[i + 1], 16)
                val lo = Character.digit(segment[i + 2], 16)
                if (hi < 0 || lo < 0) throw InvalidPathException("잘못된 퍼센트 인코딩: '$segment'")
                out.write((hi shl 4) or lo)
                i += 3
            } else {
                out.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(out.toByteArray())).toString()
        } catch (e: CharacterCodingException) {
            throw InvalidPathException("UTF-8 이 아닌 경로: '$segment'")
        }
    }
}

/** 요청 경로를 해석할 수 없을 때. 전송 계층은 400 으로 응답한다. */
public class InvalidPathException(message: String) : IllegalArgumentException(message)
