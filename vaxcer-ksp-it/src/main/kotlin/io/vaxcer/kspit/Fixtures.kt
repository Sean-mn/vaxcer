package io.vaxcer.kspit

import io.vaxcer.core.Bean
import io.vaxcer.core.Component
import io.vaxcer.core.ConditionalOnProperty
import io.vaxcer.core.Configuration
import io.vaxcer.core.ConfigurationProperties
import io.vaxcer.core.PostConstruct
import io.vaxcer.core.PreDestroy
import io.vaxcer.core.Primary
import io.vaxcer.core.Profile
import io.vaxcer.core.Qualifier
import io.vaxcer.core.Repository
import io.vaxcer.core.Service
import io.vaxcer.core.Value
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.RestController
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class KspApp

// 생성자 주입과 인터페이스
interface Notifier {
    val channel: String
}

@Component
@Primary
class EmailNotifier : Notifier {
    override val channel = "email"
}

@Component(name = "sms")
class SmsNotifier : Notifier {
    override val channel = "sms"
}

@Repository
class OrderRepository {
    fun find(id: Long) = "order-$id"
}

@Service
class OrderService(
    val repository: OrderRepository,
    val notifier: Notifier,                 // @Primary
    @Qualifier("sms") val sms: Notifier,    // 이름으로
    val all: List<Notifier>,                // 전부
    val missing: Runnable?,                 // 없으면 null
) {
    val events = mutableListOf<String>()

    @PostConstruct
    fun init() {
        events += "init"
    }

    @PreDestroy
    fun destroy() {
        LifecycleLog.destroyed += "orderService"
    }
}

object LifecycleLog {
    val destroyed = mutableListOf<String>()
}

// 중첩 클래스, object
class Outer {
    @Component
    class Nested(val repository: OrderRepository)
}

@Component
object Clock {
    fun now() = 42L
}

// 설정
@ConfigurationProperties("shop")
data class ShopProperties(val name: String, val timeout: Duration = 3.seconds, val tags: List<String> = emptyList())

@Component
class Labels(
    @Value("\${label.greeting:hello}") val greeting: String,
    @Value("\${label.retries}") val retries: Int,
    @Value("\${label.hosts:a,b}") val hosts: List<String>,
    @Value("prefix-\${label.name:none}") val mixed: String,
    @Value("\${label.optional}") val optional: String?,
)

@Configuration
class AppConfig {
    @Bean
    fun greeting(shop: ShopProperties): Greeting = Greeting("welcome to ${shop.name}")

    @Bean(name = "loudGreeting")
    @ConditionalOnProperty("feature.loud", havingValue = "on")
    fun loud(base: Greeting): Shout = Shout(base.text.uppercase())

    @Bean
    @Profile("dev")
    fun devOnly(): DevTool = DevTool()
}

data class Greeting(val text: String)
data class Shout(val text: String)
class DevTool

@Component
@ConditionalOnProperty("feature.beta", matchIfMissing = true)
class BetaFeature

@Component
@Profile("prod", "staging")
class ProdOnly

// 생성 코드로 만들지 않고 리플렉션으로 넘기는 경우
@Component
class WithDefaults(val repository: OrderRepository, val size: Int = 10)

@Component
class PrivateConstructor private constructor(val repository: OrderRepository)

// 웹: @RestController 는 @Component 를 메타 어노테이션으로 가진다
@RestController
class OrderController(private val service: OrderService, private val shop: ShopProperties) {
    @GetMapping("/orders/{id}")
    suspend fun get(@PathVariable id: Long) = mapOf("order" to service.repository.find(id), "shop" to shop.name, "notifier" to service.notifier.channel)
}
