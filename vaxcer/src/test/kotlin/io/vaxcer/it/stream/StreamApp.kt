package io.vaxcer.it.stream

import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.RestController
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.http.ResponseEntity
import io.vaxcer.web.http.ServerSentEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.seconds

class StreamApp

data class Price(val symbol: String, val value: Int)

@RestController
@RequestMapping("/stream")
class StreamController {
    private fun prices(count: Int = 3): Flow<Price> = flow {
        repeat(count) {
            emit(Price("VX", 100 + it))
            delay(20)
        }
    }

    @GetMapping("/prices")
    fun list(): Flow<Price> = prices()

    @GetMapping("/empty")
    fun empty(): Flow<Price> = emptyFlow()

    @GetMapping("/events")
    fun events(): Flow<ServerSentEvent<Price>> = prices().map {
        ServerSentEvent(it, event = "price", id = it.value.toString(), retry = if (it.value == 100) 3.seconds else null)
    }

    @GetMapping("/lines")
    suspend fun lines(): Flow<String> = flow { emit("a\n"); emit("b\n") }

    @GetMapping("/entity")
    fun entity(): ResponseEntity<Flow<Price>> = ResponseEntity(prices(2), HttpStatus.ACCEPTED).header("X-Kind", "stream")
}
