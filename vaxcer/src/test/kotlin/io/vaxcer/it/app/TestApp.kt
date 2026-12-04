package io.vaxcer.it.app

import io.vaxcer.core.Bean
import io.vaxcer.core.Component
import io.vaxcer.core.Configuration
import io.vaxcer.core.Repository
import io.vaxcer.core.Service
import io.vaxcer.runtime.RequestContext
import io.vaxcer.web.annotation.Blocking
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
import io.vaxcer.web.http.HttpRequest
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.http.ResponseEntity
import io.vaxcer.web.mvc.ArgumentBinder
import io.vaxcer.web.mvc.ArgumentResolver
import io.vaxcer.web.mvc.MethodParameter
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class TestApp

data class User(val id: Long, val name: String, val joined: LocalDate)
data class CreateUser(val name: String, val joined: LocalDate = LocalDate.of(2026, 1, 1))
enum class Sort { NAME, ID }

class Clock(val today: LocalDate)

@Configuration
class AppConfig {
    @Bean
    fun clock(): Clock = Clock(LocalDate.of(2026, 12, 4))
}

@Repository
class UserRepository {
    private val store = ConcurrentHashMap<Long, User>()
    private val seq = AtomicLong()

    suspend fun save(name: String, joined: LocalDate): User {
        delay(1)
        return User(seq.incrementAndGet(), name, joined).also { store[it.id] = it }
    }

    fun find(id: Long): User? = store[id]
    fun all(): List<User> = store.values.sortedBy { it.id }
    fun delete(id: Long) = store.remove(id) != null
}

@Service
class UserService(private val repository: UserRepository, val clock: Clock) {
    suspend fun create(req: CreateUser) = repository.save(req.name, req.joined)
    fun find(id: Long) = repository.find(id) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "user $id 가 없습니다")
    fun list(limit: Int, sort: Sort) = repository.all()
        .let { users -> if (sort == Sort.NAME) users.sortedBy { it.name } else users }
        .take(limit)
    fun delete(id: Long) {
        if (!repository.delete(id)) throw ResponseStatusException(HttpStatus.NOT_FOUND)
    }
}

/** 사용자 정의 리졸버: @CurrentTenant 파라미터에 X-Tenant 헤더 값을 넣는다. */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
annotation class CurrentTenant

@Component
class TenantResolver : ArgumentResolver {
    override fun binderFor(parameter: MethodParameter): ArgumentBinder? {
        if (parameter.annotation<CurrentTenant>() == null) return null
        return ArgumentBinder { it.headers["X-Tenant"] ?: "public" }
    }
}

@RestController
@RequestMapping("/users")
class UserController(private val userService: UserService) {

    @GetMapping
    suspend fun list(@RequestParam limit: Int = 10, sort: Sort = Sort.ID): List<User> = userService.list(limit, sort)

    @GetMapping("/{id}")
    suspend fun get(@PathVariable id: Long): User = userService.find(id)

    @PostMapping
    @ResponseStatus(201)
    suspend fun create(@RequestBody req: CreateUser): User = userService.create(req)

    @DeleteMapping("/{id}")
    @ResponseStatus(204)
    suspend fun delete(@PathVariable id: Long) = userService.delete(id)

    @PostMapping("/with-location")
    suspend fun createWithLocation(@RequestBody req: CreateUser): ResponseEntity<User> {
        val user = userService.create(req)
        return ResponseEntity.created("/users/${user.id}", user)
    }
}

@RestController
class MiscController(private val userService: UserService) {

    @GetMapping("/today")
    fun today(): LocalDate = userService.clock.today

    @GetMapping("/thread/plain")
    fun plainThread(): String = Thread.currentThread().name

    @GetMapping("/thread/suspend")
    suspend fun suspendThread(): String = Thread.currentThread().name

    @GetMapping("/thread/blocking")
    @Blocking
    suspend fun blockingThread(): String = Thread.currentThread().name

    @GetMapping("/greet")
    fun greet(name: String = "world", @RequestParam excited: Boolean? = null): String =
        "hello $name" + if (excited == true) "!" else ""

    @GetMapping("/sum")
    suspend fun sum(@RequestParam values: List<Int>): Int = values.sum()

    @GetMapping("/headers")
    suspend fun headers(@RequestHeader userAgent: String, @RequestHeader("X-Trace") trace: String?): Map<String, String?> =
        mapOf("userAgent" to userAgent, "trace" to trace)

    @GetMapping("/request")
    suspend fun request(request: HttpRequest, context: RequestContext): Map<String, String> =
        mapOf("path" to request.path, "requestId" to context.requestId)

    @GetMapping("/tenant")
    suspend fun tenant(@CurrentTenant tenant: String): String = tenant

    @PostMapping("/echo")
    suspend fun echo(@RequestBody body: String): String = body

    @GetMapping("/boom")
    suspend fun boom(): String = error("secret internal detail")

    @GetMapping("/many/{a}/{b}")
    suspend fun many(
        @PathVariable a: Int,
        @PathVariable b: Int,
        c: Int = 3,
        d: Long = 4,
        e: Boolean = true,
        f: String = "f",
    ): String = "$a $b $c $d $e $f"
}
