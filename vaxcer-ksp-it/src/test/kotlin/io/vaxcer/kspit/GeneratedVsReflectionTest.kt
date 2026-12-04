package io.vaxcer.kspit

import io.vaxcer.core.container.BeanContainer
import io.vaxcer.core.container.BeanCreationException
import io.vaxcer.core.env.Environment
import io.vaxcer.test.TestClient
import io.vaxcer.test.VaxcerTest
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class GeneratedVsReflectionTest {
    private val baseProperties = arrayOf(
        "shop.name" to "vaxcer-mart",
        "label.retries" to "3",
        "label.name" to "vx",
    )

    private fun container(mode: String, vararg extra: Pair<String, String>, profiles: Set<String> = emptySet()): BeanContainer {
        val env = Environment.of(*baseProperties, *extra, "vaxcer.di.mode" to mode, profiles = profiles.toList())
        return BeanContainer(env).apply { scan("io.vaxcer.kspit"); refresh() }
    }

    /** 컨테이너 내용을 비교 가능한 형태로. */
    private fun snapshot(c: BeanContainer): Map<String, Any?> {
        val service = c.get<OrderService>()
        val labels = c.get<Labels>()
        return mapOf(
            "names" to c.beanNames.sorted(),
            "notifier" to service.notifier.channel,
            "sms" to service.sms.channel,
            "all" to service.all.map { it.channel }.sorted(),
            "missing" to service.missing,
            "events" to service.events,
            "labels" to listOf(labels.greeting, labels.retries, labels.hosts, labels.mixed, labels.optional),
            "shop" to c.get<ShopProperties>(),
            "greeting" to c.get<Greeting>(),
            "shout" to c.getOrNull<Shout>(),
            "dev" to (c.getOrNull<DevTool>() != null),
            "beta" to (c.getOrNull<BetaFeature>() != null),
            "prod" to (c.getOrNull<ProdOnly>() != null),
            "nested" to (c.get<Outer.Nested>().repository === c.get<OrderRepository>()),
            "clock" to c.get<Clock>().now(),
            "defaults" to c.get<WithDefaults>().size,
            "private" to (c.getOrNull<PrivateConstructor>() != null),
        )
    }

    @Test
    fun `생성 코드와 리플렉션이 같은 컨테이너를 만든다 (기본 설정)`() {
        val generated = container("generated")
        val reflection = container("reflection")
        assertEquals("generated", generated.definitionMode)
        assertEquals("reflection", reflection.definitionMode)
        assertEquals(snapshot(reflection), snapshot(generated))

        val s = snapshot(generated)
        assertEquals("email", s["notifier"])
        assertEquals("sms", s["sms"])
        assertEquals(listOf("email", "sms"), s["all"])
        assertNull(s["missing"])
        assertEquals(listOf("init"), s["events"])
        assertEquals(listOf("hello", 3, listOf("a", "b"), "prefix-vx", null), s["labels"])
        assertEquals(ShopProperties("vaxcer-mart", 3.seconds), s["shop"])
        assertEquals(Greeting("welcome to vaxcer-mart"), s["greeting"])
        assertEquals(true, s["beta"])
        assertEquals(10, s["defaults"])
        assertEquals(true, s["private"])
        generated.close()
        reflection.close()
    }

    @Test
    fun `조건과 프로필도 같게 판정한다`() {
        val extra = arrayOf("feature.loud" to "on", "feature.beta" to "false", "shop.tags" to "x,y", "label.optional" to "set")
        val generated = container("generated", *extra, profiles = setOf("dev", "staging"))
        val reflection = container("reflection", *extra, profiles = setOf("dev", "staging"))
        assertEquals(snapshot(reflection), snapshot(generated))

        val s = snapshot(generated)
        assertEquals(Shout("WELCOME TO VAXCER-MART"), s["shout"])
        assertEquals(true, s["dev"])
        assertEquals(false, s["beta"])
        assertEquals(true, s["prod"])
        assertTrue("loudGreeting" in generated.beanNames)
    }

    @Test
    fun `종료 콜백도 동작한다`() {
        LifecycleLog.destroyed.clear()
        container("generated").close()
        assertEquals(listOf("orderService"), LifecycleLog.destroyed)
    }

    @Test
    fun `오류 메시지도 같은 규칙을 따른다`() {
        val generated = assertFailsWith<BeanCreationException> { container("generated", "label.retries" to "many") }
        val reflection = assertFailsWith<BeanCreationException> { container("reflection", "label.retries" to "many") }
        assertContains(generated.message!!, "'many'")
        assertContains(reflection.message!!, "'many'")

        val missing = assertFailsWith<BeanCreationException> {
            BeanContainer(Environment.of("label.retries" to "1", "vaxcer.di.mode" to "generated")).apply { scan("io.vaxcer.kspit"); refresh() }
        }
        assertContains(missing.message!!, "shop.name")
    }

    @Test
    fun `생성 정의가 없는 패키지에서 generated 모드는 실패한다`() {
        val e = assertFailsWith<IllegalStateException> {
            BeanContainer(Environment.of("vaxcer.di.mode" to "generated")).scan("io.vaxcer.nothing")
        }
        assertContains(e.message!!, "vaxcer-ksp")
    }
}

@VaxcerTest(KspApp::class, properties = ["shop.name=web-mart", "label.retries=1", "vaxcer.di.mode=generated"])
class GeneratedWebAppTest(private val client: TestClient, private val service: OrderService) {
    @Test
    fun `생성된 정의로 웹 애플리케이션이 뜬다`() {
        assertIs<EmailNotifier>(service.notifier)
        client.get("/orders/7").expectStatus(200)
            .expectJson("/order", "order-7")
            .expectJson("/shop", "web-mart")
            .expectJson("/notifier", "email")
    }
}
