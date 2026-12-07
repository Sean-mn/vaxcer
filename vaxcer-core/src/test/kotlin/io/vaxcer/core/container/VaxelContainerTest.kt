package io.vaxcer.core.container

import io.vaxcer.core.Component
import io.vaxcer.core.Configuration
import io.vaxcer.core.PostConstruct
import io.vaxcer.core.PreDestroy
import io.vaxcer.core.Primary
import io.vaxcer.core.Qualifier
import io.vaxcer.core.Vaxel
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class VaxelContainerTest {

    private fun container(vararg types: kotlin.reflect.KClass<*>) =
        VaxelContainer().apply { types.forEach(::registerClass); refresh() }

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
        val c = container(MemoryStore::class)
        assertSame(c.get<MemoryStore>(), c.get<Store>())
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

    @Component
    @Target(AnnotationTarget.ANNOTATION_CLASS)
    private annotation class Managed

    @Managed
    private annotation class Adapter(val name: String)

    @Adapter("localStore")
    class LocalStore : Store

    @Test
    fun `조합한 컴포넌트의 이름으로 조회한다`() {
        val c = container(LocalStore::class)
        assertSame(c.get<LocalStore>(), c.get<Store>("localStore"))
    }

    @Test
    fun `Qualifier 와 파라미터 이름으로 고른다`() {
        val c = container(Cache1::class, Cache2::class, UsesQualified::class, UsesByName::class)
        assertTrue(c.get<UsesQualified>().store is Cache2)
        assertTrue(c.get<UsesByName>().cache1 is Cache1)
    }

    @Test
    fun `고를 수 없으면 후보를 나열하며 실패한다`() {
        val e = assertFailsWith<NoUniqueVaxelException> { container(Cache1::class, Cache2::class, Ambiguous::class) }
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
        val vaxel = c.get<OptionalDeps>()
        assertNull(vaxel.missing)
        assertEquals("default", vaxel.label)
    }

    class NeedsMissing(val missing: Missing)

    @Test
    fun `필수 의존성이 없으면 어떤 파라미터인지 알려준다`() {
        val e = assertFailsWith<NoSuchVaxelException> { container(NeedsMissing::class) }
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

    // ---------- @Configuration / @Vaxel ----------

    class Client(val url: String)
    class Api(val client: Client)

    @Configuration
    class ClientConfig {
        @Vaxel
        fun client(): Client = Client("http://example")

        @Vaxel(name = "api")
        fun createApi(client: Client): Api = Api(client)
    }

    @Test
    fun `팩토리 메서드의 결과를 다른 팩토리에 주입한다`() {
        val c = container(ClientConfig::class)
        assertEquals("http://example", c.get<Api>().client.url)
        assertTrue("api" in c.vaxelNames)
    }

    @Configuration
    class CountConfig {
        @Vaxel("count")
        fun countValue(): Int = 3
    }

    class Counts(val count: Int, val counts: List<Int>)

    @Test
    fun `기본형 팩토리 값을 이름과 상위 타입과 목록으로 주입한다`() {
        val c = VaxelContainer().apply {
            registerInstance("defaultCount", 10, fallback = true)
            registerClass(CountConfig::class)
            registerClass(Counts::class)
            refresh()
        }
        assertEquals(3, c.get<Counts>().count)
        assertEquals(listOf(3), c.get<Counts>().counts)
        assertEquals(3, c.get<Number>("count"))
        assertNull(c.getOrNull<Int>("defaultCount"))
    }

    // ---------- 기본 Vaxel ----------

    open class Codec(val name: String)
    class CustomCodec : Codec("custom")

    @Test
    fun `사용자 Vaxel이 있으면 fallback Vaxel은 버려진다`() {
        val c = VaxelContainer().apply {
            registerInstance("defaultCodec", Codec("default"), fallback = true)
            registerClass(CustomCodec::class)
            refresh()
        }
        assertEquals("custom", c.get<Codec>().name)
        assertEquals(1, c.getAll<Codec>().size)
    }

    @Test
    fun `사용자 Vaxel이 없으면 fallback Vaxel을 쓴다`() {
        val c = VaxelContainer().apply {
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
    fun `생성자 예외는 Vaxel 이름과 원인을 담는다`() {
        val e = assertFailsWith<VaxelCreationException> { container(Exploding::class) }
        assertContains(e.message!!, "exploding")
        assertEquals("boom", e.cause?.message)
    }

    @Test
    fun `컨테이너 자신을 주입받을 수 있다`() {
        val c = container()
        assertSame(c, c.get<VaxelContainer>())
        assertSame(c, c.get<VaxelContainer>("vaxelContainer"))
    }
}
