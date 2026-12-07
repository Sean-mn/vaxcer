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
    fun `injects a ConfigurationProperties Vaxel`() {
        val c = container(Environment.of("payment.api-url" to "https://pay", "payment.timeout" to "10s"), PaymentProperties::class, PaymentClient::class)
        assertEquals(PaymentProperties("https://pay", 10.seconds), c.get<PaymentClient>().props)
    }

    @Test
    fun `reports the missing key for a required ConfigurationProperties value`() {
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
    fun `Value supports defaults, conversion, lists, and embedded placeholders`() {
        val greeter = container(Environment.of("app.retries" to "3", "app.name" to "vx"), Greeter::class).get<Greeter>()
        assertEquals("hello", greeter.greeting)
        assertEquals(3, greeter.retries)
        assertEquals(listOf("a", "b"), greeter.hosts)
        assertEquals("prefix-vx", greeter.label)
        assertNull(greeter.optional)
    }

    @Test
    fun `Value rejects a missing required key`() {
        val e = assertFailsWith<VaxelCreationException> { container(Environment.of(), Greeter::class) }
        assertContains(e.message!!, "app.retries")
    }

    interface Mailer
    @Profile("prod")
    class SmtpMailer : Mailer
    @Profile("!prod")
    class LogMailer : Mailer

    @Test
    fun `Profile selects the matching implementation`() {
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
    fun `Vaxel factory methods support conditions and Value injection`() {
        assertEquals("memory", container(Environment.of(profiles = listOf("test")), StoreConfig::class).get<Store>().kind)
        assertEquals("disk:/data", container(Environment.of("store.path" to "/data"), StoreConfig::class).get<Store>().kind)
    }

    @Test
    fun `injects the Environment`() {
        val env = Environment.of("a" to "1")
        assertEquals("1", container(env).get<Environment>()["a"])
    }
}
