package io.vaxcer.test.fixture

import io.vaxcer.VaxcerBuilder
import io.vaxcer.core.Service
import io.vaxcer.core.Value
import io.vaxcer.test.VaxcerTestConfigurer
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestHeader
import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.annotation.RestController
import java.util.concurrent.atomic.AtomicInteger

class FixtureApp

interface Greeter {
    fun greet(name: String): String
}

@Service
class DefaultGreeter(@Value("\${greeting.prefix:Hello}") private val prefix: String) : Greeter {
    override fun greet(name: String) = "$prefix, $name"
}

data class Note(val id: Int, val text: String, val tags: List<String>)
data class NewNote(val text: String, val tags: List<String> = emptyList())

@RestController
class FixtureController(private val greeter: Greeter) {
    private val ids = AtomicInteger()

    @GetMapping("/greet/{name}")
    suspend fun greet(@PathVariable name: String) = mapOf("message" to greeter.greet(name), "length" to name.length.toLong())

    @PostMapping("/notes")
    @ResponseStatus(201)
    suspend fun create(@RequestBody note: NewNote, @RequestHeader("X-User") user: String) =
        Note(ids.incrementAndGet(), "$user: ${note.text}", note.tags)
}

class FakeGreeter : Greeter {
    override fun greet(name: String) = "fake $name"
}

class FakeGreeterConfigurer : VaxcerTestConfigurer {
    override fun configure(builder: VaxcerBuilder) {
        builder.beans { replace(Greeter::class, FakeGreeter()) }
    }
}
