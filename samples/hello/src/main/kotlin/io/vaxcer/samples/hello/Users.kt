package io.vaxcer.samples.hello

import io.vaxcer.core.Repository
import io.vaxcer.core.Service
import io.vaxcer.web.annotation.Blocking
import io.vaxcer.web.annotation.DeleteMapping
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.RequestParam
import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.annotation.RestController
import io.vaxcer.web.error.ResponseStatusException
import io.vaxcer.web.http.HttpStatus
import io.vaxcer.web.http.StandardHttpStatus
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong


data class User(val id: Long, val name: String)
data class CreateUserRequest(val name: String)

@Repository
class UserRepository {
    private val store = ConcurrentHashMap<Long, User>()
    private val seq = AtomicLong()

    suspend fun findById(id: Long): User? = store[id]
    suspend fun findAll(limit: Int): List<User> = store.values.take(limit)
    suspend fun save(name: String): User = User(seq.incrementAndGet(), name).also { store[it.id] = it }
    suspend fun delete(id: Long): Boolean = store.remove(id) != null
}

@Service
class UserService(private val repository: UserRepository) {
    suspend fun find(id: Long): User =
        repository.findById(id) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "user $id 가 없습니다")
    suspend fun list(limit: Int): List<User> = repository.findAll(limit)
    suspend fun create(req: CreateUserRequest): User = repository.save(req.name)
    suspend fun delete(id: Long) {
        repository.delete(id)
    }
}

@RestController
@RequestMapping("/users")
class UserController(private val userService: UserService) {

    @GetMapping
    suspend fun list(@RequestParam limit: Int = 20): List<User> = userService.list(limit)

    @GetMapping("/{id}")
    suspend fun get(@PathVariable id: Long): User = userService.find(id)

    @PostMapping
    @ResponseStatus(status = StandardHttpStatus.CREATED)
    suspend fun create(@RequestBody req: CreateUserRequest): User = userService.create(req)

    @DeleteMapping("/{id}")
    @ResponseStatus(204)
    suspend fun delete(@PathVariable id: Long) = userService.delete(id)

    /** 블로킹 호출이 있는 핸들러는 @Blocking 을 붙이면 워커 풀에서 실행된다. 없으면 이벤트루프에서 실행된다. */
    @GetMapping("/report")
    @Blocking
    fun report(): String {
        Thread.sleep(100) // JDBC 같은 블로킹 호출 자리
        return "report"
    }
}
