package io.vaxcer.it.client.consumer

import io.vaxcer.core.Service
import io.vaxcer.web.annotation.DeleteMapping
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestHeader
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.RequestParam
import io.vaxcer.web.annotation.RestController
import io.vaxcer.web.client.ClientResponse
import io.vaxcer.web.client.HttpClient

class ConsumerApp

data class Item(val id: Long, val name: String, val tags: List<String>)
data class NewItem(val name: String, val tags: List<String>)

@HttpClient(url = "\${upstream.url}/api")
@RequestMapping("/items")
interface ItemClient {
    @GetMapping("/{id}")
    suspend fun find(@PathVariable id: Long): Item?

    @GetMapping("/{id}")
    suspend fun get(@PathVariable id: Long): Item

    @GetMapping
    suspend fun list(@RequestParam tag: String? = null): List<Item>

    @PostMapping
    suspend fun create(@RequestBody item: NewItem, @RequestHeader("X-Api-Key") apiKey: String): Item

    @DeleteMapping("/{id}")
    suspend fun delete(@PathVariable id: Long)
}

@HttpClient(url = "\${upstream.url}", name = "misc")
interface MiscClient {
    @GetMapping("/misc/request-id")
    suspend fun requestId(): String

    @GetMapping("/misc/echo/{value}")
    suspend fun echo(@PathVariable value: String, @RequestParam q: String): Map<String, String>

    @GetMapping("/misc/slow")
    suspend fun slow(): String

    @GetMapping("/misc/boom")
    suspend fun boom(): ClientResponse
}

@Service
class CatalogService(private val items: ItemClient) {
    suspend fun summary(tag: String): Map<String, Any> {
        val found = items.list(tag)
        return mapOf("tag" to tag, "count" to found.size, "names" to found.map { it.name })
    }
}

@RestController
class GatewayController(private val catalog: CatalogService, private val misc: MiscClient) {
    @GetMapping("/summary/{tag}")
    suspend fun summary(@PathVariable tag: String) = catalog.summary(tag)

    /** 이 요청의 X-Request-Id 가 upstream 까지 전달되는지 */
    @GetMapping("/relay-request-id")
    suspend fun relay(): String = misc.requestId()

    @GetMapping("/slow")
    suspend fun slow(): String = misc.slow()
}
