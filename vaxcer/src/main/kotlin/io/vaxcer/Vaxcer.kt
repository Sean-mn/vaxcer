package io.vaxcer

import io.vaxcer.core.ApplicationWorker
import io.vaxcer.core.VaxcerModule
import io.vaxcer.core.container.VaxelContainer
import io.vaxcer.core.container.VaxelDefinition
import io.vaxcer.core.container.InjectionPoint
import io.vaxcer.core.env.Environment
import io.vaxcer.core.env.EnvironmentLoader
import io.vaxcer.core.sortedByOrder
import io.vaxcer.netty.NettyHttpServer
import io.vaxcer.runtime.BlockingDispatcher
import io.vaxcer.web.HttpExchangeObserver
import io.vaxcer.web.WebHandler
import io.vaxcer.web.annotation.ControllerAdvice
import io.vaxcer.web.annotation.RestController
import io.vaxcer.web.client.HttpClient
import io.vaxcer.web.client.HttpInterfaceClients
import io.vaxcer.web.client.WebClient
import io.vaxcer.web.cors.CorsConfig
import io.vaxcer.web.cors.CorsFilter
import io.vaxcer.web.error.DefaultErrorHandler
import io.vaxcer.web.error.ErrorHandler
import io.vaxcer.web.filter.WebFilter
import io.vaxcer.web.json.JacksonJsonCodec
import io.vaxcer.web.json.JsonCodec
import io.vaxcer.web.json.defaultJsonMapper
import io.vaxcer.web.mvc.ArgumentResolver
import io.vaxcer.web.mvc.ControllerRegistrar
import io.vaxcer.web.mvc.GeneratedInvokers
import io.vaxcer.web.mvc.HandlerInterceptor
import io.vaxcer.web.routing.RouteAccess
import io.vaxcer.web.routing.RouteContributor
import io.vaxcer.web.routing.Router
import io.vaxcer.web.routing.RoutesBuilder
import io.vaxcer.web.routing.VaxcerDsl
import io.vaxcer.web.routing.routes
import io.vaxcer.web.server.HttpServer
import io.vaxcer.web.server.ServerConfig
import io.vaxcer.web.server.Transport
import io.vaxcer.web.validation.BodyValidator
import kotlin.reflect.KClass
import kotlin.reflect.full.findAnnotation
import kotlin.time.Duration
import org.slf4j.LoggerFactory
import tools.jackson.databind.json.JsonMapper

/**
 * 애플리케이션을 띄운다. [T] 의 패키지 아래를 스캔해서 Vaxel을 만들고, `@RestController` 를 라우터에 등록한 뒤 서버를 시작한다.
 *
 * ```
 * class App
 *
 * fun main() {
 *     runVaxcer<App> { port = 8080 }.awaitTermination()
 * }
 * ```
 */
public inline fun <reified T : Any> runVaxcer(noinline configure: VaxcerBuilder.() -> Unit = {}): VaxcerApplication =
    runVaxcer(T::class, configure)

public fun runVaxcer(application: KClass<*>, configure: VaxcerBuilder.() -> Unit = {}): VaxcerApplication {
    val builder = VaxcerBuilder().apply(configure)
    if (builder.scanPackages.isEmpty()) builder.scanPackages += application.java.packageName
    return builder.launch()
}

/**
 * 컨테이너 없이 람다 라우트만으로 서버를 구성한다. 작은 서비스나 테스트용.
 *
 * ```
 * vaxcer {
 *     routes { get("/hello") { HttpResponse.ok("hello") } }
 * }.start().awaitTermination()
 * ```
 */
public fun vaxcer(block: VaxcerBuilder.() -> Unit): HttpServer {
    val builder = VaxcerBuilder().apply(block)
    val settings = builder.resolveSettings()
    val codec = JacksonJsonCodec(defaultJsonMapper())
    val router = Router().apply { builder.routeBlocks.forEach { routes(it) } }
    BlockingDispatcher.configure(settings.blockingThreads)
    val webHandler = WebHandler(
        router, DefaultErrorHandler(codec), (builder.filters + settings.corsFilters).sortedByOrder(),
        access = settings.routeAccess(builder.routeAccess),
    )
    return NettyHttpServer(settings.serverConfig(builder.installShutdownHook), webHandler)
}

/**
 * 애플리케이션 구성. 서버 설정 값은 코드에서 지정하면 코드가 우선하고, 지정하지 않으면 설정 파일/환경변수
 * (`vaxcer.server.port`, `VAXCER_SERVER_PORT` 등), 그것도 없으면 기본값을 쓴다.
 */
@VaxcerDsl
public class VaxcerBuilder @PublishedApi internal constructor() {
    /** `vaxcer.server.host`, 기본 0.0.0.0 */
    public var host: String? = null
    /** `vaxcer.server.port`, 기본 8080. 0 이면 빈 포트를 고른다. */
    public var port: Int? = null
    /** `vaxcer.server.io-threads`, 기본 0 (CPU 코어 수의 2배) */
    public var ioThreads: Int? = null
    /** `vaxcer.server.max-content-length`, 기본 10MB */
    public var maxContentLength: Int? = null
    /** `vaxcer.server.shutdown-grace-period`, 기본 10s */
    public var shutdownGracePeriod: Duration? = null
    /** `vaxcer.server.transport`, 기본 AUTO (Linux 는 epoll, macOS 는 kqueue, native 의존성이 없으면 nio) */
    public var transport: Transport? = null
    /** `vaxcer.blocking.threads`, 기본 64 */
    public var blockingThreads: Int? = null
    /** `vaxcer.blocking.detection`, 기본 true */
    public var blockingDetection: Boolean? = null
    /** `vaxcer.blocking.warn-threshold`, 기본 200ms */
    public var blockedThreadThreshold: Duration? = null

    /** 라우팅 후 적용할 접근 정책. runVaxcer에서는 등록된 RouteAccess Vaxel도 사용할 수 있다. */
    public var routeAccess: RouteAccess? = null

    public var installShutdownHook: Boolean = true

    /** 비우면 애플리케이션 클래스의 패키지를 스캔한다. */
    public val scanPackages: MutableList<String> = mutableListOf()

    internal val routeBlocks = mutableListOf<RoutesBuilder.() -> Unit>()
    internal val vaxelRegistrations = mutableListOf<VaxelContainer.() -> Unit>()
    internal val filters = mutableListOf<WebFilter>()
    private val overrides = LinkedHashMap<String, String>()
    private val activeProfiles = mutableListOf<String>()

    /** 가장 높은 우선순위의 설정 값. 테스트에서 설정을 바꿀 때 쓴다. */
    public fun properties(vararg entries: Pair<String, Any>) {
        entries.forEach { (key, value) -> overrides[key] = value.toString() }
    }

    /** 활성 프로필을 더한다. 설정 `vaxcer.profiles.active` 의 프로필과 합쳐진다. */
    public fun profiles(vararg names: String) {
        activeProfiles += names
    }

    /** 컨트롤러와 함께 람다 라우트도 등록할 수 있다. */
    public fun routes(block: RoutesBuilder.() -> Unit) {
        routeBlocks += block
    }

    /** Vaxel로 등록하지 않고 필터를 추가한다. Vaxel로 등록한 필터와 함께 `@Order` 순서로 정렬된다. */
    public fun filter(filter: WebFilter) {
        filters += filter
    }

    /** CORS 를 켠다. `filter(CorsFilter(config))` 와 같다. */
    public fun cors(config: CorsConfig = CorsConfig()) {
        filters += CorsFilter(config)
    }

    /** 스캔 외에 Vaxel을 직접 등록한다. 테스트에서 대체 구현을 넣을 때 쓴다. */
    public fun vaxels(block: VaxelContainer.() -> Unit) {
        vaxelRegistrations += block
    }

    /** 코드 > 설정 > 기본값 순서로 정한 최종 값. */
    internal class Settings(
        val environment: Environment,
        private val server: ServerProperties,
        private val builder: VaxcerBuilder,
        blocking: BlockingProperties,
    ) {
        val blockingThreads: Int = builder.blockingThreads ?: blocking.threads
        val shutdownGracePeriod: Duration = builder.shutdownGracePeriod ?: server.shutdownGracePeriod
        private val threshold: Duration? =
            if (builder.blockingDetection ?: blocking.detection) builder.blockedThreadThreshold ?: blocking.warnThreshold else null
        val corsFilters: List<WebFilter> = if (server.cors.enabled) listOf(CorsFilter(server.cors.toConfig())) else emptyList()

        fun routeAccess(access: RouteAccess?): RouteAccess? {
            check(access != null || environment.property<Boolean>("vaxcer.security.enabled") != true) {
                "vaxcer.security.enabled=true 에는 vaxcer-security와 runVaxcer 또는 명시적인 routeAccess가 필요합니다"
            }
            return access
        }

        fun serverConfig(installHook: Boolean) = ServerConfig(
            host = builder.host ?: server.host,
            port = builder.port ?: server.port,
            ioThreads = builder.ioThreads ?: server.ioThreads,
            maxContentLength = builder.maxContentLength ?: server.maxContentLength.intBytes,
            installShutdownHook = installHook,
            blockedThreadThreshold = threshold,
            transport = builder.transport ?: server.transport,
            maxStreamingContentLength = server.maxStreamingContentLength?.bytes ?: -1,
        )
    }

    internal fun resolveSettings(): Settings {
        val environment = EnvironmentLoader(overrides = overrides, profiles = activeProfiles).load()
        return Settings(
            environment = environment,
            server = environment.bind<ServerProperties>("vaxcer.server"),
            builder = this,
            blocking = environment.bind<VaxcerProperties>("vaxcer").blocking,
        )
    }

    internal fun launch(): VaxcerApplication {
        val startedAt = System.nanoTime()
        val settings = resolveSettings()
        BlockingDispatcher.configure(settings.blockingThreads)

        val container = VaxelContainer(settings.environment)
        routeAccess?.let { container.registerInstance("builderRouteAccess", it) }
        registerFrameworkDefaults(container)
        container.scan(*scanPackages.toTypedArray())
        registerHttpClients(container)
        vaxelRegistrations.forEach { container.it() }

        val server: HttpServer
        val workers: List<ApplicationWorker>
        try {
            container.refresh()
            val codec = container.get<JsonCodec>()
            val router = Router()
            val registrar = ControllerRegistrar(
                router = router,
                codec = codec,
                customResolvers = container.getAll<ArgumentResolver>().sortedByOrder(),
                interceptors = container.getAll<HandlerInterceptor>().sortedByOrder(),
                validator = container.getOrNull<BodyValidator>(),
                // vaxcer.di.mode=reflection 이면 생성 코드를 쓰지 않는다 (비교, 문제 확인용)
                invokers = if (settings.environment["vaxcer.di.mode"].equals("reflection", ignoreCase = true)) GeneratedInvokers.EMPTY else GeneratedInvokers.load(),
            )
            container.vaxelsAnnotatedWith(RestController::class).forEach { registrar.register(it) }
            container.vaxelsAnnotatedWith(ControllerAdvice::class).forEach { registrar.registerAdvice(it) }
            routeBlocks.forEach { router.routes(it) }
            container.getAll<RouteContributor>().forEach { router.routes(it::register) }
            if (registrar.generatedHandlerCount > 0) {
                log.info("핸들러 {}개 중 {}개를 생성된 호출 코드로 부릅니다", registrar.handlerCount, registrar.generatedHandlerCount)
            }

            val webHandler = WebHandler(
                router = router,
                errorHandler = registrar.errorHandler(container.get<ErrorHandler>()),
                filters = (container.getAll<WebFilter>() + filters + settings.corsFilters).sortedByOrder(),
                access = settings.routeAccess(routeAccess ?: container.getOrNull<RouteAccess>()),
            )
            // 워커, 서버와 컨테이너의 종료 순서는 애플리케이션이 관리한다.
            workers = container.getAll<ApplicationWorker>().sortedByOrder()
            val observer = container.getOrNull<HttpExchangeObserver>()
            server = NettyHttpServer(settings.serverConfig(installHook = false), webHandler, observer).start()
        } catch (e: Throwable) {
            container.close()
            throw e
        }

        val app = VaxcerApplication(container, server, settings.shutdownGracePeriod)
        app.startWorkers(workers)
        if (installShutdownHook) {
            try {
                app.installShutdownHook()
            } catch (e: IllegalStateException) {
                app.stop()
                throw e
            }
        }
        val millis = (System.nanoTime() - startedAt) / 1_000_000
        log.info("Vaxcer application started in {} ms (port {})", millis, server.port)
        return app
    }

    /** 사용자가 같은 타입의 Vaxel을 만들면 버려지는 기본 Vaxel들. */
    private fun registerFrameworkDefaults(container: VaxelContainer) {
        container.register(VaxelDefinition("jsonMapper", JsonMapper::class, fallback = true, source = "vaxcer 기본값") { defaultJsonMapper() })
        container.register(VaxelDefinition("jsonCodec", JacksonJsonCodec::class, fallbackFor = JsonCodec::class, source = "vaxcer 기본값") { resolver ->
            JacksonJsonCodec(resolver.resolve(InjectionPoint(JsonMapper::class))!!)
        })
        container.register(VaxelDefinition("errorHandler", DefaultErrorHandler::class, fallbackFor = ErrorHandler::class, source = "vaxcer 기본값") { resolver ->
            DefaultErrorHandler(resolver.resolve(InjectionPoint(JsonCodec::class))!!)
        })
        if (ValidationSupport.isAvailable()) container.register(ValidationSupport.defaultDefinition())
        container.register(VaxelDefinition("webClient", WebClient::class, fallback = true, source = "vaxcer 기본값") { resolver ->
            WebClient.create(
                codec = resolver.resolve(InjectionPoint(JsonCodec::class))!!,
                options = container.environment.bind<HttpClientProperties>("vaxcer.http.client").toOptions(),
            )
        })

        // vaxcer-data, vaxcer-data-redis처럼 클래스패스에 있는 확장 모듈
        val modules = VaxcerModule.discover()
        modules.forEach { it.configure(container) }
        if (modules.isNotEmpty()) log.info("Vaxcer modules: {}", modules.joinToString { it.name })
    }

    /** 스캔 패키지 안의 `@HttpClient` 인터페이스를 프록시 Vaxel로 등록한다. 기본 [WebClient] 의 연결 풀을 함께 쓴다. */
    private fun registerHttpClients(container: VaxelContainer) {
        val environment = container.environment
        for (type in container.findInterfaces(HttpClient::class, *scanPackages.toTypedArray())) {
            val annotation = type.findAnnotation<HttpClient>()!!
            val name = annotation.name.ifEmpty { type.simpleName!!.replaceFirstChar { it.lowercase() } }
            container.register(VaxelDefinition(name, type, source = "@HttpClient ${type.qualifiedName}") { resolver ->
                val url = environment.resolvePlaceholders(annotation.url)
                val client = resolver.resolve(InjectionPoint(WebClient::class))!!
                HttpInterfaceClients.create(type, client.withBaseUrl(url))
            })
        }
    }

    private companion object {
        private val log = LoggerFactory.getLogger(VaxcerBuilder::class.java)
    }
}
