package io.vaxcer.core.env

import io.vaxcer.core.convert.DataSize
import org.junit.jupiter.api.Test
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
    @Test
    fun `높은 우선순위의 값은 같은 키와 하위 소스의 리스트를 덮어쓴다`() {
        val high = PropertySource("override", mapOf("app.name" to "custom", "app.servers[0].host" to "primary"))
        val low = PropertySource("base", mapOf(
            "app.name" to "default",
            "app.greeting" to "hello \${app.name}",
            "app.servers[0].host" to "a",
            "app.servers[1].host" to "b",
        ))
        val env = Environment(listOf(high, low), emptyList(), emptyMap())

        assertEquals("hello custom", env["app.greeting"])
        assertEquals("primary", env["app.servers[0].host"])
        assertNull(env["app.servers[1].host"])
    }

    @Test
    fun `활성 프로필과 부정 조건을 판정한다`() {
        val env = Environment.of(profiles = listOf("dev", "local"))
        assertTrue(env.acceptsProfiles("local"))
        assertTrue(env.acceptsProfiles("!prod"))
        assertTrue(!env.acceptsProfiles("prod", "!dev"))
    }

    @Test
    fun `kebab, camel, snake 표기를 같은 키로 본다`() {
        val env = Environment.of("vaxcer.server.max-content-length" to "10MB")
        assertEquals("10MB", env["vaxcer.server.maxContentLength"])
        assertEquals("10MB", env["VAXCER.SERVER.MAX_CONTENT_LENGTH"])
    }

    @Test
    fun `환경변수의 숫자 세그먼트는 리스트 인덱스다`() {
        assertEquals("app.servers[0].host", PropertyKeys.fromEnvironmentVariable("APP_SERVERS_0_HOST"))
    }

    // ---------- 치환 ----------

    @Test
    fun `치환은 기본값, 환경변수 이름, 중첩을 지원하고 순환과 누락은 실패한다`() {
        val env = Environment(
            sources = listOf(PropertySource("inline", mapOf(
                "a" to "\${missing:fallback}",
                "b" to "\${DB_PASSWORD}",
                "c" to "x-\${a}-\${missing2:\${a}}",
                "loop1" to "\${loop2}",
                "loop2" to "\${loop1}",
                "broken" to "\${nope}",
            ))),
            activeProfiles = emptyList(),
            environmentVariables = mapOf("DB_PASSWORD" to "s3cret"),
        )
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
    fun `문자열 맵의 점 키와 대괄호 키는 설정 우선순위에 따라 병합한다`() {
        val high = PropertySource("프로필", mapOf(
            "options.ssl.protocol" to "\${protocol}",
            "options.[ssl.protocol.version]" to "TLSv1.3",
            "protocol" to "TLS",
        ))
        val low = PropertySource("기본", mapOf(
            "options.[ssl.protocol]" to "\${missing}",
            "options.ssl.protocol.version" to "TLSv1.2",
            "options.[client.id]" to "app",
        ))
        val env = Environment(listOf(high, low), emptyList(), emptyMap())

        assertEquals(
            mapOf("ssl.protocol" to "TLS", "ssl.protocol.version" to "TLSv1.3", "client.id" to "app"),
            env.property<Map<String, String>>("options"),
        )
    }

    @Test
    fun `객체 및 리스트 값을 갖는 맵은 하위 키를 타입에 맞게 읽는다`() {
        val env = Environment.of(
            "pools.[east.primary].size" to "2",
            "labels.[east.primary][0]" to "a",
            "labels.[east.primary][1]" to "b",
        )

        assertEquals(mapOf("east.primary" to Pool(size = 2)), env.property<Map<String, Pool>>("pools"))
        assertEquals(mapOf("east.primary" to listOf("a", "b")), env.property<Map<String, List<String>>>("labels"))
        assertFailsWith<ConfigurationException> { env.property<Map<String, String>>("labels") }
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
