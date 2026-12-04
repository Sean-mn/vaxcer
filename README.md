# Vaxcer

Spring MVC 처럼 쓰는 Kotlin 코루틴 기반 논블로킹 웹 프레임워크.

```kotlin
@RestController
@RequestMapping("/users")
class UserController(private val userService: UserService) {

    @GetMapping("/{id}")
    suspend fun get(@PathVariable id: Long): User = userService.find(id)

    @PostMapping
    @ResponseStatus(201)
    suspend fun create(@RequestBody req: CreateUserRequest): User = userService.create(req)
}

class App

fun main() {
    runVaxcer<App>().awaitTermination()
}
```

```yaml
# application.yml
server:
  port: 8080
```

## 데이터베이스 / Redis

`io.github.tmp-it-play:vaxcer-data` 와 쓰는 DB 의 R2DBC 드라이버(`org.postgresql:r2dbc-postgresql`, `io.asyncer:r2dbc-mysql`, `org.mariadb:r2dbc-mariadb`), 또는 `io.github.tmp-it-play:vaxcer-redis` 를 추가하고 설정하면 바로 주입받을 수 있다.

```yaml
datasource:
  url: r2dbc:postgresql://localhost:5432/app
  username: app
  password: ${DB_PASSWORD}
redis:
  url: redis://localhost:6379
```

```kotlin
@Repository
class UserRepository(private val db: DatabaseClient) {
    suspend fun find(id: Long): User? =
        db.sql("select * from users where id = :id").bind("id", id).mapTo<User>().oneOrNull()
}
```

## 다른 서비스 호출

```kotlin
@HttpClient(url = "\${services.user.url}")
interface UserClient {
    @GetMapping("/users/{id}")
    suspend fun find(@PathVariable id: Long): User?   // 404 면 null
}
```

스캔 패키지 안의 `@HttpClient` 인터페이스는 빈으로 등록된다. 직접 호출할 때는 `WebClient` 를 주입받는다. 시간 제한은 `http.client.connect-timeout`, `http.client.read-timeout` 으로 정한다.

## 테스트

`testImplementation("io.github.tmp-it-play:vaxcer-test")`

```kotlin
@VaxcerTest(App::class, properties = ["feature.enabled=true"])
class UserApiTest(private val client: TestClient) {
    @Test
    fun `사용자 생성`() {
        client.post("/users", CreateUserRequest("kim")).expectStatus(201).expectJson("/name", "kim")
    }
}
```

## 스트리밍

`Flow` 를 반환하면 받는 대로 보낸다. 기본은 JSON 배열이고, `Accept: application/x-ndjson` 이면 줄 단위 JSON, `Accept: text/event-stream` 이거나 요소가 `ServerSentEvent` 면 SSE 로 보낸다.

```kotlin
@GetMapping("/prices")
fun prices(): Flow<ServerSentEvent<Price>> = feed.map { ServerSentEvent(it, event = "price") }
```

## 큰 업로드

`@RequestBody` 로 `Flow` 를 받으면 본문을 모으지 않고 받는 대로 읽는다. `server.max-content-length` 와 상관없고, 한도는 `server.max-streaming-content-length` 로 정한다.

```kotlin
@PostMapping("/files")
suspend fun upload(@RequestBody body: Flow<ByteArray>): Stored = storage.save(body)

@PostMapping("/events")   // Content-Type: application/x-ndjson, 줄마다 JSON 하나
suspend fun ingest(@RequestBody @Valid events: Flow<Event>) = events.collect { repository.insert(it) }
```

## 성능 설정

- `server.transport`: 기본 `auto` (Linux epoll, macOS kqueue). `nio`, `epoll`, `kqueue`, `io_uring` 으로 지정할 수 있다.
- 빈 정의와 핸들러 호출 코드를 컴파일 시점에 만들려면 KSP 를 적용한다. 시작할 때 클래스패스 스캔과 리플렉션 생성을 하지 않고, 요청마다 핸들러를 리플렉션 없이 직접 부른다.

```kotlin
plugins { id("com.google.devtools.ksp") }
dependencies { ksp("io.github.tmp-it-play:vaxcer-ksp") }
```

## 네이티브 이미지

KSP 를 적용한 앱은 GraalVM native image 로 바로 빌드할 수 있다. 프레임워크와 KSP 가 필요한 메타데이터를 만들기 때문에 tracing agent 를 돌리지 않아도 된다.

```kotlin
plugins {
    id("com.google.devtools.ksp")
    id("org.graalvm.buildtools.native")
}
dependencies { ksp("io.github.tmp-it-play:vaxcer-ksp") }
graalvmNative { binaries.named("main") { mainClass.set("com.example.AppKt") } }
```

```bash
GRAALVM_HOME=/path/to/graalvm ./gradlew nativeCompile
```

- 컴포넌트는 KSP 를 적용한 모듈에 있어야 한다 (네이티브에서는 클래스패스 스캔을 하지 않는다).
- 직접 리플렉션을 쓰는 라이브러리나 코드는 따로 메타데이터가 필요하다.
- 네이티브에서 `server.transport=auto` 는 NIO 를 쓴다.

벤치마크 결과는 [docs/benchmarks.md](docs/benchmarks.md).

진행 상황은 [docs/roadmap.md](docs/roadmap.md) 참고.

## 빌드

```
./gradlew build
./gradlew :samples:hello:run
```

JDK 21 이상이 필요하다.
