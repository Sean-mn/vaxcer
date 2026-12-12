package mixed

import io.vaxcer.runVaxcer
import io.vaxcer.web.annotation.Blocking
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.RestController
import java.nio.file.Files
import java.nio.file.Path

class App

@RestController
class Controller {
    @GetMapping("/fast")
    fun fast(): String = "fast"

    @GetMapping("/direct")
    fun direct(): String = synchronousCall()

    @Blocking
    @GetMapping("/offloaded")
    fun offloaded(): String = synchronousCall()

    private fun synchronousCall(): String {
        // Simulate the wait inside a synchronous SDK call.
        Thread.sleep(50)
        return "slow"
    }
}

fun main(args: Array<String>) {
    val app = runVaxcer<App> {
        host = "127.0.0.1"
        port = 0
        ioThreads = 2
    }
    Files.writeString(Path.of(args.single()), app.port.toString())
    app.awaitTermination()
}
