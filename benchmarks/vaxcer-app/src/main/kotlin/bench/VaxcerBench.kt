package bench

import io.vaxcer.runVaxcer
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.RequestParam
import io.vaxcer.web.annotation.RestController
import kotlinx.coroutines.delay

class VaxcerBench

data class Message(val message: String)
data class UserView(val id: Long, val name: String, val q: String)

@RestController
class BenchController {
    @GetMapping("/plaintext")
    fun plaintext(): String = "Hello, World!"

    @GetMapping("/json")
    fun json(): Message = Message("Hello, World!")

    @GetMapping("/users/{id}")
    fun user(@PathVariable id: Long, @RequestParam q: String): UserView = UserView(id, "user-$id", q)

    @GetMapping("/delay")
    suspend fun delayed(): String {
        delay(10)
        return "done"
    }
}

fun main() {
    runVaxcer<VaxcerBench> { port = System.getenv("PORT")?.toInt() ?: 8080 }.awaitTermination()
}
