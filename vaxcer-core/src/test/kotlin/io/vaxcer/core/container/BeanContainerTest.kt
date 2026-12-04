package io.vaxcer.core.container

import io.vaxcer.core.Bean
import io.vaxcer.core.Configuration
import io.vaxcer.core.PostConstruct
import io.vaxcer.core.PreDestroy
import io.vaxcer.core.Primary
import io.vaxcer.core.Qualifier
import io.vaxcer.core.container.scan.Greeter
import io.vaxcer.core.container.scan.GreetingService
import io.vaxcer.core.container.scan.Named
import io.vaxcer.core.container.scan.Outer
import io.vaxcer.core.container.scan.SingletonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BeanContainerTest {

    private fun container(vararg types: kotlin.reflect.KClass<*>) =
        BeanContainer().apply { types.forEach(::registerClass); refresh() }

    // ---------- 기본 주입 ----------

    class Repo
    class Service(val repo: Repo)
    class Controller(val service: Service, val repo: Repo)

    @Test
    fun `생성자 주입과 싱글톤`() {
        val c = container(Controller::class, Service::class, Repo::class)
        val controller = c.get<Controller>()
        assertSame(c.get<Service>(), controller.service)
        assertSame(c.get<Repo>(), controller.service.repo)
        assertSame(controller.repo, controller.service.repo)
    }

    @Test
    fun `인터페이스 타입으로 조회`() {
        val c = BeanContainer().apply { scan("io.vaxcer.core.container.scan"); refresh() }
        assertEquals("hello vaxcer", c.get<Greeter>().greet())
    }

    // ---------- 스캔 ----------

    @Test
    fun `컴포넌트 스캔은 메타 어노테이션, 이름 지정, 중첩 클래스, object 를 처리하고 추상 클래스는 건너뛴다`() {
        val c = BeanContainer().apply { scan("io.vaxcer.core.container.scan"); refresh() }
        assertTrue("greetingService" in c.beanNames)
        assertTrue("greetingRepository" in c.beanNames)
        assertTrue("customNamed" in c.beanNames)
        assertTrue("nestedComponent" in c.beanNames)
        assertSame(SingletonObject, c.get<SingletonObject>())
        c.get<Named>()
        c.get<Outer.NestedComponent>()
        c.get<GreetingService>()
    }

    // ---------- 선택 규칙 ----------

    interface Store
    class MemoryStore : Store
    @Primary
    class DiskStore : Store
    class UsesStore(val store: Store)

    @Test
    fun `후보가 여럿이면 Primary 를 고른다`() {
        val c = container(MemoryStore::class, DiskStore::class, UsesStore::class)
        assertTrue(c.get<UsesStore>().store is DiskStore)
    }

    class Cache1 : Store
    class Cache2 : Store
    class UsesQualified(@Qualifier("cache2") val store: Store)
    class UsesByName(val cache1: Store)
    class Ambiguous(val store: Store)

    @Test
    fun `Qualifier 와 파라미터 이름으로 고른다`() {
        val c = container(Cache1::class, Cache2::class, UsesQualified::class, UsesByName::class)
        assertTrue(c.get<UsesQualified>().store is Cache2)
        assertTrue(c.get<UsesByName>().cache1 is Cache1)
    }

    @Test
    fun `고를 수 없으면 후보를 나열하며 실패한다`() {
        val e = assertFailsWith<NoUniqueBeanException> { container(Cache1::class, Cache2::class, Ambiguous::class) }
        assertContains(e.message!!, "cache1")
        assertContains(e.message!!, "cache2")
    }

    class UsesAll(val stores: List<Store>)

    @Test
    fun `List 파라미터는 모든 후보를 받는다`() {
        val c = container(Cache1::class, Cache2::class, UsesAll::class)
        assertEquals(2, c.get<UsesAll>().stores.size)
    }

    class Missing
    class OptionalDeps(val missing: Missing?, val label: String = "default")

    @Test
    fun `nullable 과 기본값 파라미터는 선택 의존성이다`() {
        val c = container(OptionalDeps::class)
        val bean = c.get<OptionalDeps>()
        assertNull(bean.missing)
        assertEquals("default", bean.label)
    }

    class NeedsMissing(val missing: Missing)

    @Test
    fun `필수 의존성이 없으면 어떤 파라미터인지 알려준다`() {
        val e = assertFailsWith<NoSuchBeanException> { container(NeedsMissing::class) }
        assertContains(e.message!!, "NeedsMissing")
        assertContains(e.message!!, "missing")
    }

    class A(val b: B)
    class B(val c: C)
    class C(val a: A)

    @Test
    fun `순환 의존성은 경로와 함께 실패한다`() {
        val e = assertFailsWith<CircularDependencyException> { container(A::class, B::class, C::class) }
        assertContains(e.message!!, "a -> b -> c -> a")
    }

    // ---------- @Configuration / @Bean ----------

    class Client(val url: String)
    class Api(val client: Client)

    @Configuration
    class ClientConfig {
        @Bean
        fun client(): Client = Client("http://example")

        @Bean(name = "api")
        fun createApi(client: Client): Api = Api(client)
    }

    @Test
    fun `Bean 메서드가 만든 빈을 주입한다`() {
        val c = container(ClientConfig::class)
        assertEquals("http://example", c.get<Api>().client.url)
        assertTrue("api" in c.beanNames)
    }

    // ---------- 기본 빈 ----------

    open class Codec(val name: String)
    class CustomCodec : Codec("custom")

    @Test
    fun `사용자 빈이 있으면 fallback 빈은 버려진다`() {
        val c = BeanContainer().apply {
            registerInstance("defaultCodec", Codec("default"), fallback = true)
            registerClass(CustomCodec::class)
            refresh()
        }
        assertEquals("custom", c.get<Codec>().name)
        assertEquals(1, c.getAll<Codec>().size)
    }

    @Test
    fun `사용자 빈이 없으면 fallback 빈을 쓴다`() {
        val c = BeanContainer().apply {
            registerInstance("defaultCodec", Codec("default"), fallback = true)
            refresh()
        }
        assertEquals("default", c.get<Codec>().name)
    }

    // ---------- 생명주기 ----------

    class Events {
        val log = mutableListOf<String>()
    }

    class First(private val events: Events) {
        @PostConstruct
        fun init() { events.log += "first:init" }

        @PreDestroy
        fun shutdown() { events.log += "first:destroy" }
    }

    class Second(private val events: Events, @Suppress("unused") val first: First) : AutoCloseable {
        @PostConstruct
        fun init() { events.log += "second:init" }

        override fun close() { events.log += "second:close" }
    }

    @Test
    fun `PostConstruct 는 생성 순서, 종료는 역순`() {
        val c = container(Second::class, First::class, Events::class)
        val events = c.get<Events>()
        c.close()
        assertEquals(listOf("first:init", "second:init", "second:close", "first:destroy"), events.log)
    }

    class Exploding {
        init { error("boom") }
    }

    @Test
    fun `생성자 예외는 빈 이름과 원인을 담는다`() {
        val e = assertFailsWith<BeanCreationException> { container(Exploding::class) }
        assertContains(e.message!!, "exploding")
        assertEquals("boom", e.cause?.message)
    }

    @Test
    fun `컨테이너 자신을 주입받을 수 있다`() {
        val c = container()
        assertSame(c, c.get<BeanContainer>())
    }
}
