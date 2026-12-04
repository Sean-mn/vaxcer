package io.vaxcer.it.client.invalid

import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.client.HttpClient

class InvalidClientApp

@HttpClient(url = "http://localhost:1")
interface BlockingClient {
    @GetMapping("/x")
    fun notSuspend(): String
}
