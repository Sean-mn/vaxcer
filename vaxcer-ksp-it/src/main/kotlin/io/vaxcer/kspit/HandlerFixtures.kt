package io.vaxcer.kspit

import io.vaxcer.web.annotation.Blocking
import io.vaxcer.web.annotation.ExceptionHandler
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.RequestParam
import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.annotation.RestController
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpResponse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.yield

data class Item(val name: String, val qty: Int)

class Teapot(message: String) : RuntimeException(message)

/** 핸들러 호출 코드 생성의 여러 경우를 모은 컨트롤러. */
@RestController
@RequestMapping("/h")
class HandlerController {
    @GetMapping("/plain/{id}")
    fun plain(@PathVariable id: Long, @RequestParam tag: String?): String = "plain-$id-$tag"

    @GetMapping("/suspend")
    suspend fun suspending(@RequestParam n: Int): Map<String, Int> {
        yield() // 실제로 중단될 수 있는 경로
        return mapOf("n" to n * 2)
    }

    // 기본값 파라미터: 빠진 값은 기본값으로
    @GetMapping("/defaults")
    fun defaults(@RequestParam page: Int = 1, @RequestParam size: Int = 20, @RequestParam sort: String = "id"): String = "$page/$size/$sort"

    @GetMapping("/list")
    fun list(@RequestParam ids: List<Long>): Long = ids.sum()

    @PostMapping("/items")
    @ResponseStatus(201)
    suspend fun create(@RequestBody item: Item, request: HttpRequest): Item = item.copy(name = "${item.name}@${request.path}")

    @PostMapping("/stream")
    suspend fun stream(@RequestBody items: Flow<Item>): Int = items.toList().sumOf { it.qty }

    @Blocking
    @GetMapping("/blocking")
    fun blocking(): String = "onEventLoop=" + Thread.currentThread().javaClass.name.contains("FastThreadLocal")

    @GetMapping("/fail")
    fun fail(): String = throw Teapot("short and stout")

    @GetMapping("/unit")
    fun unit() {}

    @GetMapping("/response")
    fun response(): HttpResponse = HttpResponse.ok("raw")

    @ExceptionHandler
    @ResponseStatus(418)
    fun teapot(e: Teapot): Map<String, String> = mapOf("error" to e.message!!)

    // private 함수는 리플렉션으로 부른다
    @GetMapping("/private")
    private fun hidden(): String = "hidden"
}
