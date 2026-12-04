package bench

import kotlinx.coroutines.delay
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@SpringBootApplication(proxyBeanMethods = false)
open class WebfluxBench

data class Message(val message: String)
data class UserView(val id: Long, val name: String, val q: String)

@RestController
class BenchController {
    @GetMapping("/plaintext", produces = ["text/plain"])
    fun plaintext(): String = "Hello, World!"

    @GetMapping("/json")
    fun json(): Message = Message("Hello, World!")

    @GetMapping("/users/{id}")
    fun user(@PathVariable id: Long, @RequestParam q: String): UserView = UserView(id, "user-$id", q)

    @GetMapping("/delay", produces = ["text/plain"])
    suspend fun delayed(): String {
        delay(10)
        return "done"
    }
}

fun main(args: Array<String>) {
    System.setProperty("server.port", System.getenv("PORT") ?: "8080")
    runApplication<WebfluxBench>(*args)
}
