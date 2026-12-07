package io.vaxcer.core.container

import io.vaxcer.core.Vaxel
import io.vaxcer.core.ConditionalOnProperty
import io.vaxcer.core.Configuration
import io.vaxcer.core.ConfigurationProperties
import io.vaxcer.core.Profile
import io.vaxcer.core.Value
import io.vaxcer.core.env.Environment
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class ConfigurationVaxelsTest {
    private fun container(env: Environment, vararg types: KClass<*>) =
        VaxelContainer(env).apply { types.forEach(::registerClass); refresh() }

    @ConfigurationProperties("payment")
    data class PaymentProperties(val apiUrl: String, val timeout: Duration = 3.seconds)

    class PaymentClient(val props: PaymentProperties)

    @Test
    fun `ConfigurationProperties Vaxel을 주입한다`() {
        val c = container(Environment.of("payment.api-url" to "https://pay", "payment.timeout" to "10s"), PaymentProperties::class, PaymentClient::class)
        assertEquals(PaymentProperties("https://pay", 10.seconds), c.get<PaymentClient>().props)
    }

    @Test
    fun `ConfigurationProperties 필수 값이 없으면 키 이름과 함께 실패한다`() {
        val e = assertFailsWith<VaxelCreationException> { container(Environment.of(), PaymentProperties::class) }
        assertContains(e.message!!, "payment.api-url")
    }

    class Greeter(
        @Value("\${app.greeting:hello}") val greeting: String,
        @Value("\${app.retries}") val retries: Int,
        @Value("\${app.hosts:a,b}") val hosts: List<String>,
        @Value("prefix-\${app.name:none}") val label: String,
        @Value("\${app.optional}") val optional: String?,
    )

    @Test
    fun `Value 는 기본값, 타입 변환, 리스트, 섞인 문자열을 지원한다`() {
        val greeter = container(Environment.of("app.retries" to "3", "app.name" to "vx"), Greeter::class).get<Greeter>()
        assertEquals("hello", greeter.greeting)
        assertEquals(3, greeter.retries)
        assertEquals(listOf("a", "b"), greeter.hosts)
        assertEquals("prefix-vx", greeter.label)
        assertNull(greeter.optional)
    }

    @Test
    fun `Value 의 필수 키가 없으면 실패한다`() {
        val e = assertFailsWith<VaxelCreationException> { container(Environment.of(), Greeter::class) }
        assertContains(e.message!!, "app.retries")
    }

    interface Mailer
    @Profile("prod")
    class SmtpMailer : Mailer
    @Profile("!prod")
    class LogMailer : Mailer

    @Test
    fun `Profile 로 구현을 고른다`() {
        assertEquals(SmtpMailer::class, container(Environment.of(profiles = listOf("prod")), SmtpMailer::class, LogMailer::class).get<Mailer>()::class)
        assertEquals(LogMailer::class, container(Environment.of(), SmtpMailer::class, LogMailer::class).get<Mailer>()::class)
    }

    @ConditionalOnProperty("features.cache.enabled")
    class CacheFeature

    @ConditionalOnProperty("features.mode", havingValue = "fast", matchIfMissing = true)
    class FastMode

    @Test
    fun `ConditionalOnProperty`() {
        assertNull(container(Environment.of(), CacheFeature::class).getOrNull<CacheFeature>())
        assertNull(container(Environment.of("features.cache.enabled" to "false"), CacheFeature::class).getOrNull<CacheFeature>())
        container(Environment.of("features.cache.enabled" to "true"), CacheFeature::class).get<CacheFeature>()

        container(Environment.of(), FastMode::class).get<FastMode>()
        container(Environment.of("features.mode" to "FAST"), FastMode::class).get<FastMode>()
        assertNull(container(Environment.of("features.mode" to "slow"), FastMode::class).getOrNull<FastMode>())
    }

    class Store(val kind: String)

    @Configuration
    class StoreConfig {
        @Vaxel
        @Profile("test")
        fun memoryStore() = Store("memory")

        @Vaxel
        @Profile("!test")
        fun diskStore(@Value("\${store.path:/tmp}") path: String) = Store("disk:$path")
    }

    @Test
    fun `Vaxel 메서드에도 조건과 Value 를 쓴다`() {
        assertEquals("memory", container(Environment.of(profiles = listOf("test")), StoreConfig::class).get<Store>().kind)
        assertEquals("disk:/data", container(Environment.of("store.path" to "/data"), StoreConfig::class).get<Store>().kind)
    }

    @Test
    fun `Environment 를 주입받는다`() {
        val env = Environment.of("a" to "1")
        assertEquals("1", container(env).get<Environment>()["a"])
    }
}
