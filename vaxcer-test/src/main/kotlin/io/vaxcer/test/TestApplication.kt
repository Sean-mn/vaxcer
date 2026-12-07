package io.vaxcer.test

import io.vaxcer.VaxcerApplication
import io.vaxcer.VaxcerBuilder
import io.vaxcer.runVaxcer
import tools.jackson.databind.json.JsonMapper
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds

/**
 * 테스트용으로 띄운 애플리케이션. 빈 포트에서 시작하고 종료 훅을 걸지 않는다.
 *
 * ```
 * startTestApplication<App> {
 *     vaxels { replace(PaymentGateway::class, FakePaymentGateway()) }
 * }.use { app ->
 *     app.client.get("/health").expectStatus(200)
 * }
 * ```
 */
public class TestApplication internal constructor(
    public val application: VaxcerApplication,
) : AutoCloseable {
    public val port: Int get() = application.port

    /** 이 애플리케이션을 부르는 클라이언트. 애플리케이션의 JsonMapper 로 본문을 변환한다. */
    public val client: TestClient = TestClient(
        "http://127.0.0.1:${application.port}",
        application.container.getOrNull<JsonMapper>() ?: JsonMapper.builder().findAndAddModules().build(),
    )

    public fun <T : Any> vaxel(type: KClass<T>): T = application.container.get(type)

    public inline fun <reified T : Any> vaxel(): T = vaxel(T::class)

    override fun close() {
        application.stop()
    }
}

public inline fun <reified T : Any> startTestApplication(noinline configure: VaxcerBuilder.() -> Unit = {}): TestApplication =
    startTestApplication(T::class, configure)

/** 기본값: 빈 포트, 종료 훅 없음, 종료 대기 1초, 바인드 주소 127.0.0.1. [configure] 에서 바꿀 수 있다. */
public fun startTestApplication(application: KClass<*>, configure: VaxcerBuilder.() -> Unit = {}): TestApplication =
    TestApplication(
        runVaxcer(application) {
            host = "127.0.0.1"
            port = 0
            installShutdownHook = false
            shutdownGracePeriod = 1.seconds
            configure()
        },
    )
