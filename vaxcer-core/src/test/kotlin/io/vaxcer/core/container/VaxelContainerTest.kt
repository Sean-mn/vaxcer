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

    // ---------- Dependency injection ----------

    class Repo
    class Service(val repo: Repo)
    class Controller(val service: Service, val repo: Repo)

    @Test
    fun `constructor injection uses the same singleton`() {
        val c = container(Controller::class, Service::class, Repo::class)
        val controller = c.get<Controller>()
        assertSame(c.get<Service>(), controller.service)
        assertSame(c.get<Repo>(), controller.service.repo)
        assertSame(controller.repo, controller.service.repo)
    }

    @Test
    fun `looks up a Vaxel by interface type`() {
        val c = container(MemoryStore::class)
        assertSame(c.get<MemoryStore>(), c.get<Store>())
    }

    // ---------- Candidate selection ----------

    interface Store
    class MemoryStore : Store
    @Primary
    class DiskStore : Store
    class UsesStore(val store: Store)

    @Test
    fun `selects the Primary candidate when several Vaxels match`() {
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
    fun `looks up a component by its composed annotation name`() {
        val c = container(LocalStore::class)
        assertSame(c.get<LocalStore>(), c.get<Store>("localStore"))
    }

    @Test
    fun `selects candidates by Qualifier and parameter name`() {
        val c = container(Cache1::class, Cache2::class, UsesQualified::class, UsesByName::class)
        assertTrue(c.get<UsesQualified>().store is Cache2)
        assertTrue(c.get<UsesByName>().cache1 is Cache1)
    }

    @Test
    fun `lists ambiguous candidates in the error`() {
        val e = assertFailsWith<NoUniqueVaxelException> { container(Cache1::class, Cache2::class, Ambiguous::class) }
        assertContains(e.message!!, "cache1")
        assertContains(e.message!!, "cache2")
    }

    class UsesAll(val stores: List<Store>)

    @Test
    fun `injects all candidates into a List parameter`() {
        val c = container(Cache1::class, Cache2::class, UsesAll::class)
        assertEquals(2, c.get<UsesAll>().stores.size)
    }

    class Missing
    class OptionalDeps(val missing: Missing?, val label: String = "default")

    @Test
    fun `nullable parameters and parameters with defaults accept missing dependencies`() {
        val c = container(OptionalDeps::class)
        val vaxel = c.get<OptionalDeps>()
        assertNull(vaxel.missing)
        assertEquals("default", vaxel.label)
    }

    class NeedsMissing(val missing: Missing)

    @Test
    fun `identifies the parameter whose required dependency is missing`() {
        val e = assertFailsWith<NoSuchVaxelException> { container(NeedsMissing::class) }
        assertContains(e.message!!, "NeedsMissing")
        assertContains(e.message!!, "missing")
    }

    class A(val b: B)
    class B(val c: C)
    class C(val a: A)

    @Test
    fun `reports the path of a circular dependency`() {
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
    fun `injects the result of one factory method into another`() {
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
    fun `injects primitive factory values by name, supertype, and list`() {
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

    // ---------- Fallback Vaxels ----------

    open class Codec(val name: String)
    class CustomCodec : Codec("custom")

    @Test
    fun `a user Vaxel replaces a matching fallback`() {
        val c = VaxelContainer().apply {
            registerInstance("defaultCodec", Codec("default"), fallback = true)
            registerClass(CustomCodec::class)
            refresh()
        }
        assertEquals("custom", c.get<Codec>().name)
        assertEquals(1, c.getAll<Codec>().size)
    }

    @Test
    fun `uses the fallback when no user Vaxel matches`() {
        val c = VaxelContainer().apply {
            registerInstance("defaultCodec", Codec("default"), fallback = true)
            refresh()
        }
        assertEquals("default", c.get<Codec>().name)
    }

    // ---------- Lifecycle ----------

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
    fun `calls PostConstruct in creation order and closes in reverse order`() {
        val c = container(Second::class, First::class, Events::class)
        val events = c.get<Events>()
        c.close()
        assertEquals(listOf("first:init", "second:init", "second:close", "first:destroy"), events.log)
    }

    class Exploding {
        init { error("boom") }
    }

    @Test
    fun `a constructor failure includes the Vaxel name and cause`() {
        val e = assertFailsWith<VaxelCreationException> { container(Exploding::class) }
        assertContains(e.message!!, "exploding")
        assertEquals("boom", e.cause?.message)
    }

    @Test
    fun `injects the container itself`() {
        val c = container()
        assertSame(c, c.get<VaxelContainer>())
        assertSame(c, c.get<VaxelContainer>("vaxelContainer"))
    }
}
