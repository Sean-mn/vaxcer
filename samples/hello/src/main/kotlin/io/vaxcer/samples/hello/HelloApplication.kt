package io.vaxcer.samples.hello

import io.vaxcer.runVaxcer
import io.vaxcer.web.http.HttpResponse

class HelloApplication

fun main() {
    // Read server settings from application.toml. Override the port with VAXCER_SERVER_PORT or -Dvaxcer.server.port.
    runVaxcer<HelloApplication> {
        // Lambda routes can run alongside controllers.
        routes {
            get("/ping") { HttpResponse.ok("pong") }
        }
    }.awaitTermination()
}
