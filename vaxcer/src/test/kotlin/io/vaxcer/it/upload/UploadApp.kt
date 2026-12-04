package io.vaxcer.it.upload

import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestHeader
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.RestController
import io.vaxcer.web.http.RequestBodyStream
import io.vaxcer.web.http.ServerSentEvent
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.fold
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList

class UploadApp

data class Event(@field:NotBlank val name: String, @field:Min(0) val amount: Int)

@RestController
@RequestMapping("/upload")
class UploadController {
    @PostMapping("/bytes")
    suspend fun bytes(@RequestBody body: Flow<ByteArray>): Map<String, Long> =
        mapOf("size" to body.fold(0L) { total, chunk -> total + chunk.size })

    @PostMapping("/lines")
    suspend fun lines(@RequestBody lines: Flow<String>): List<String> = lines.toList()

    @PostMapping("/events")
    suspend fun events(@RequestBody @Valid events: Flow<Event>, @RequestHeader("X-Tenant") tenant: String): Map<String, Any> {
        val all = events.toList()
        return mapOf("tenant" to tenant, "count" to all.size, "total" to all.sumOf { it.amount })
    }

    @PostMapping("/raw")
    suspend fun raw(@RequestBody body: RequestBodyStream): Map<String, Any?> {
        var size = 0L
        body.collect { size += it.size }
        return mapOf("declared" to body.contentLength, "size" to size)
    }

    /** 업로드를 받으면서 바로 응답으로 흘려보낸다 (줄마다 처리 결과). */
    @PostMapping("/echo")
    fun echo(@RequestBody events: Flow<Event>): Flow<ServerSentEvent<String>> =
        events.map { ServerSentEvent("${it.name}:${it.amount * 2}") }
}
