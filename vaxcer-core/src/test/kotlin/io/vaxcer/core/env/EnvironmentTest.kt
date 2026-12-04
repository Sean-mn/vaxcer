package io.vaxcer.core.env

import io.vaxcer.core.convert.DataSize
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class EnvironmentTest {
    @TempDir
    lateinit var workDir: Path

    private fun load(
        overrides: Map<String, String> = emptyMap(),
        profiles: List<String> = emptyList(),
        system: Map<String, String> = emptyMap(),
        env: Map<String, String> = emptyMap(),
    ) = EnvironmentLoader(overrides, profiles, workingDirectory = workDir, systemProperties = system, environmentVariables = env).load()

    // ---------- 소스와 우선순위 ----------

    @Test
    fun `classpath application yml 을 읽고 값 안의 치환을 처리한다`() {
        val env = load()
        assertEquals("core-test", env["app.name"])
        assertEquals("hello core-test", env["app.greeting"])
    }

    @Test
    fun `우선순위는 코드, 시스템 프로퍼티, 환경변수, 파일 순이다`() {
        assertEquals("from-env", load(env = mapOf("APP_NAME" to "from-env"))["app.name"])
        assertEquals("from-sys", load(system = mapOf("app.name" to "from-sys"), env = mapOf("APP_NAME" to "from-env"))["app.name"])
        assertEquals(
            "from-code",
            load(overrides = mapOf("app.name" to "from-code"), system = mapOf("app.name" to "from-sys"))["app.name"],
        )
    }

    @Test
    fun `작업 디렉터리와 config 디렉터리의 파일이 classpath 보다 우선한다`() {
        Files.writeString(workDir.resolve("application.yml"), "app:\n  name: from-workdir\n  extra: 1\n")
        Files.createDirectories(workDir.resolve("config"))
        Files.writeString(workDir.resolve("config/application.yml"), "app:\n  name: from-config-dir\n")
        val env = load()
        assertEquals("from-config-dir", env["app.name"])
        assertEquals("1", env["app.extra"])
    }

    @Test
    fun `치환된 값은 최종 우선순위의 값을 참조한다`() {
        assertEquals("hello override", load(overrides = mapOf("app.name" to "override"))["app.greeting"])
    }

    // ---------- 프로필 ----------

    @Test
    fun `프로필 파일이 기본 파일을 덮고 리스트는 통째로 바뀐다`() {
        val env = load(profiles = listOf("dev"))
        assertEquals(listOf("dev"), env.activeProfiles)
        assertEquals("core-test-dev", env["app.name"])
        assertEquals("dev.example", env["app.servers[0].host"])
        assertNull(env["app.servers[1].host"])
    }

    @Test
    fun `프로필을 설정으로 켤 수 있다`() {
        val env = load(env = mapOf("VAXCER_PROFILES_ACTIVE" to "dev,local"))
        assertEquals(listOf("dev", "local"), env.activeProfiles)
        assertEquals("core-test-dev", env["app.name"])
        assertTrue(env.acceptsProfiles("local"))
        assertTrue(env.acceptsProfiles("!prod"))
        assertTrue(!env.acceptsProfiles("prod", "!dev"))
    }

    // ---------- 키 표기 ----------

    @Test
    fun `kebab, camel, snake, 환경변수 표기를 같은 키로 본다`() {
        val env = Environment.of("server.max-connections" to "10")
        assertEquals("10", env["server.maxConnections"])
        assertEquals("10", env["SERVER.MAX_CONNECTIONS"])
        assertEquals("20", load(env = mapOf("SERVER_MAXCONNECTIONS" to "20"))["server.max-connections"])
    }

    @Test
    fun `환경변수의 숫자 세그먼트는 리스트 인덱스다`() {
        val env = load(env = mapOf("APP_SERVERS_0_HOST" to "env.example", "APP_SERVERS_0_PORT" to "9"))
        assertEquals("env.example", env["app.servers[0].host"])
        assertNull(env["app.servers[1].host"]) // 높은 소스의 리스트가 통째로 이긴다
    }

    // ---------- 치환 ----------

    @Test
    fun `치환은 기본값, 환경변수 이름, 중첩을 지원하고 순환과 누락은 실패한다`() {
        val env = EnvironmentLoader(
            overrides = mapOf(
                "a" to "\${missing:fallback}",
                "b" to "\${DB_PASSWORD}",
                "c" to "x-\${a}-\${missing2:\${a}}",
                "loop1" to "\${loop2}",
                "loop2" to "\${loop1}",
                "broken" to "\${nope}",
            ),
            workingDirectory = workDir,
            systemProperties = emptyMap(),
            environmentVariables = mapOf("DB_PASSWORD" to "s3cret"),
        ).load()
        assertEquals("fallback", env["a"])
        assertEquals("s3cret", env["b"])
        assertEquals("x-fallback-fallback", env["c"])
        assertContains(assertFailsWith<ConfigurationException> { env["loop1"] }.message!!, "순환")
        assertContains(assertFailsWith<ConfigurationException> { env["broken"] }.message!!, "nope")
    }

    // ---------- 바인딩 ----------

    data class Server(val host: String, val port: Int = 80)
    enum class Mode { READ_ONLY, READ_WRITE }
    data class Pool(val size: Int = 4, val idle: Duration = 30.seconds)
    data class AppProps(
        val name: String,
        val timeout: Duration = 1.seconds,
        val maxBody: DataSize = DataSize.ofMegabytes(1),
        val mode: Mode = Mode.READ_WRITE,
        val servers: List<Server> = emptyList(),
        val tags: Set<String> = emptySet(),
        val labels: Map<String, String> = emptyMap(),
        val pool: Pool = Pool(),
        val description: String? = null,
    )

    @Test
    fun `객체, 리스트, 맵, 기간, 크기, enum 을 바인딩한다`() {
        val env = Environment.of(
            "app.name" to "demo",
            "app.timeout" to "500ms",
            "app.max-body" to "10MB",
            "app.mode" to "read-only",
            "app.servers[0].host" to "a",
            "app.servers[1].host" to "b",
            "app.servers[1].port" to "8080",
            "app.tags" to "x, y, x",
            "app.labels.team-name" to "core",
            "app.pool.idle" to "5m",
        )
        val props = env.bind<AppProps>("app")
        assertEquals("demo", props.name)
        assertEquals(500.milliseconds, props.timeout)
        assertEquals(10L * 1024 * 1024, props.maxBody.bytes)
        assertEquals(Mode.READ_ONLY, props.mode)
        assertEquals(listOf(Server("a", 80), Server("b", 8080)), props.servers)
        assertEquals(setOf("x", "y"), props.tags)
        assertEquals(mapOf("team-name" to "core"), props.labels)
        assertEquals(Pool(4, 5.minutes), props.pool)
        assertNull(props.description)
    }

    @Test
    fun `필수 값이 없거나 변환할 수 없으면 전체 키 경로를 알려준다`() {
        assertContains(
            assertFailsWith<ConfigurationException> { Environment.of().bind<AppProps>("app") }.message!!,
            "app.name",
        )
        val e = assertFailsWith<ConfigurationException> {
            Environment.of("app.name" to "x", "app.servers[0].host" to "a", "app.servers[0].port" to "eighty").bind<AppProps>("app")
        }
        assertContains(e.message!!, "app.servers[0].port")
        assertContains(e.message!!, "eighty")
    }

    @Test
    fun `타입을 지정해 단일 값을 읽는다`() {
        val env = Environment.of("a.port" to "8080", "a.list[0]" to "1", "a.list[1]" to "2")
        assertEquals(8080, env.property<Int>("a.port"))
        assertEquals(listOf(1, 2), env.property<List<Int>>("a.list"))
        assertNull(env.property<Int>("a.nothing"))
    }
}
