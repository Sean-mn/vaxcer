package io.vaxcer.test

import io.vaxcer.VaxcerApplication
import io.vaxcer.VaxcerBuilder
import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.ParameterContext
import org.junit.jupiter.api.extension.ParameterResolutionException
import org.junit.jupiter.api.extension.ParameterResolver
import org.junit.platform.commons.support.AnnotationSupport
import io.vaxcer.core.container.InjectionPoint
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import kotlin.reflect.KClass
import kotlin.reflect.KParameter
import kotlin.reflect.jvm.kotlinFunction

/**
 * 테스트 클래스에서 애플리케이션을 띄운다. 생성자나 테스트 메서드 파라미터로
 * [TestClient], [TestApplication], [VaxcerApplication], 그리고 컨테이너의 빈을 받을 수 있다.
 *
 * 같은 설정(애플리케이션, properties, profiles, configurer)을 쓰는 테스트 클래스들은 애플리케이션 하나를 공유하고,
 * 모든 테스트가 끝나면 종료된다.
 *
 * ```
 * @VaxcerTest(App::class, properties = ["feature.enabled=true"])
 * class UserApiTest(private val client: TestClient, private val users: UserRepository) {
 *     @Test
 *     fun `사용자 조회`() {
 *         client.get("/users/1").expectStatus(200).expectJson("/name", "kim")
 *     }
 * }
 * ```
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@java.lang.annotation.Inherited // 공통 부모 테스트 클래스에 붙여도 된다
@ExtendWith(VaxcerExtension::class)
public annotation class VaxcerTest(
    val application: KClass<*>,
    /** `"key=value"` 형식. 가장 높은 우선순위의 설정이다. */
    val properties: Array<String> = [],
    val profiles: Array<String> = [],
    /** 빈 교체처럼 코드로 하는 설정. 인자 없는 생성자가 있는 클래스나 object. */
    val configurer: KClass<out VaxcerTestConfigurer> = VaxcerTestConfigurer.None::class,
)

/**
 * ```
 * class FakePayments : VaxcerTestConfigurer {
 *     override fun configure(builder: VaxcerBuilder) {
 *         builder.beans { replace(PaymentGateway::class, FakePaymentGateway()) }
 *     }
 * }
 * ```
 */
public fun interface VaxcerTestConfigurer {
    public fun configure(builder: VaxcerBuilder)

    public class None : VaxcerTestConfigurer {
        override fun configure(builder: VaxcerBuilder): Unit = Unit
    }
}

public class VaxcerExtension : BeforeAllCallback, ParameterResolver {
    private data class Key(
        val application: KClass<*>,
        val properties: List<String>,
        val profiles: List<String>,
        val configurer: KClass<*>,
    )

    /** 시작 실패를 첫 테스트가 아니라 클래스 단위로 보고한다. */
    override fun beforeAll(context: ExtensionContext) {
        application(context)
    }

    override fun supportsParameter(parameterContext: ParameterContext, extensionContext: ExtensionContext): Boolean {
        val type = parameterContext.parameter.type
        if (type in OWN_TYPES) return true
        if (type.name.startsWith("org.junit.") || type.isPrimitive) return false
        val container = application(extensionContext).application.container
        return container.getAll(type.kotlin).isNotEmpty()
    }

    override fun resolveParameter(parameterContext: ParameterContext, extensionContext: ExtensionContext): Any {
        val app = application(extensionContext)
        return when (val type = parameterContext.parameter.type) {
            TestClient::class.java -> app.client
            TestApplication::class.java -> app
            VaxcerApplication::class.java -> app.application
            else -> try {
                app.application.container.resolve(InjectionPoint(type.kotlin, preferredName = parameterName(parameterContext)))!!
            } catch (e: RuntimeException) {
                throw ParameterResolutionException("${parameterContext.parameter} 에 주입할 빈을 고를 수 없습니다: ${e.message}", e)
            }
        }
    }

    /** 같은 타입의 빈이 여럿이면 파라미터 이름이 같은 빈을 고른다. Kotlin 메타데이터에서 이름을 읽는다. */
    private fun parameterName(parameterContext: ParameterContext): String? = runCatching {
        val function = when (val executable = parameterContext.declaringExecutable) {
            is Method -> executable.kotlinFunction
            is Constructor<*> -> executable.kotlinFunction
            else -> null
        }
        function?.parameters?.filter { it.kind == KParameter.Kind.VALUE }?.getOrNull(parameterContext.index)?.name
    }.getOrNull()

    private fun application(context: ExtensionContext): TestApplication {
        val annotation = findAnnotation(context.requiredTestClass)
            ?: throw IllegalStateException("${context.requiredTestClass.name} 에 @VaxcerTest 가 없습니다")
        val key = Key(
            annotation.application,
            annotation.properties.sorted(),
            annotation.profiles.sorted(),
            annotation.configurer,
        )
        val store = context.root.getStore(NAMESPACE)
        return store.computeIfAbsent(key, { start(it) }, TestApplication::class.java)
    }

    private fun findAnnotation(testClass: Class<*>): VaxcerTest? {
        var current: Class<*>? = testClass
        while (current != null) { // @Nested 클래스는 바깥 클래스의 설정을 쓴다
            AnnotationSupport.findAnnotation(current, VaxcerTest::class.java).orElse(null)?.let { return it }
            current = current.enclosingClass
        }
        return null
    }

    private fun start(key: Key): TestApplication {
        val configurer = key.configurer.objectInstance as VaxcerTestConfigurer?
            ?: key.configurer.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance() as VaxcerTestConfigurer
        val properties = key.properties.map { entry ->
            val separator = entry.indexOf('=')
            require(separator > 0) { "@VaxcerTest properties 는 \"key=value\" 형식이어야 합니다: '$entry'" }
            entry.substring(0, separator).trim() to entry.substring(separator + 1).trim()
        }
        return startTestApplication(key.application) {
            properties(*properties.toTypedArray())
            profiles(*key.profiles.toTypedArray())
            configurer.configure(this)
        }
    }

    private companion object {
        val NAMESPACE: ExtensionContext.Namespace = ExtensionContext.Namespace.create(VaxcerExtension::class.java)
        val OWN_TYPES = setOf(TestClient::class.java, TestApplication::class.java, VaxcerApplication::class.java)
    }
}
