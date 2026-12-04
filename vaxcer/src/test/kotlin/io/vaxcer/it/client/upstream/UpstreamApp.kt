package io.vaxcer.it.client.upstream

import io.vaxcer.runtime.currentRequestContext
import io.vaxcer.web.annotation.DeleteMapping
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestHeader
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.RequestParam
import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.annotation.RestController
import io.vaxcer.web.error.ResponseStatusException
import io.vaxcer.web.http.HttpStatus
import kotlinx.coroutines.delay
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class UpstreamApp

data class Item(val id: Long, val name: String, val tags: List<String> = emptyList())
data class NewItem(val name: String, val tags: List<String> = emptyList())

@RestController
@RequestMapping("/api/items")
class ItemController {
    private val items = ConcurrentHashMap<Long, Item>()
    private val ids = AtomicInteger()

    @GetMapping("/{id}")
    suspend fun get(@PathVariable id: Long): Item = items[id] ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "item $id 없음")

    @GetMapping
    suspend fun list(@RequestParam tag: String? = null): List<Item> =
        items.values.filter { tag == null || tag in it.tags }.sortedBy { it.id }

    @PostMapping
    @ResponseStatus(201)
    suspend fun create(@RequestBody item: NewItem, @RequestHeader("X-Api-Key") key: String): Item {
        if (key != "secret") throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "bad key")
        val id = ids.incrementAndGet().toLong()
        return Item(id, item.name, item.tags).also { items[id] = it }
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(204)
    suspend fun delete(@PathVariable id: Long) {
        items.remove(id)
    }
}

@RestController
@RequestMapping("/misc")
class MiscController {
    @GetMapping("/request-id")
    suspend fun requestId(): String = currentRequestContext().requestId

    @GetMapping("/echo/{value}")
    suspend fun echo(@PathVariable value: String, @RequestParam q: String): Map<String, String> = mapOf("value" to value, "q" to q)

    @GetMapping("/slow")
    suspend fun slow(): String {
        delay(2_000)
        return "late"
    }

    @GetMapping("/boom")
    suspend fun boom(): String = throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "점검 중")
}
