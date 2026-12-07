package io.vaxcer.core

/**
 * 설정의 [prefix] 아래 값을 이 클래스의 주 생성자 파라미터에 바인딩한 Vaxel. 컴포넌트 스캔 대상이다.
 *
 * ```
 * @ConfigurationProperties("payment")
 * data class PaymentProperties(
 *     val apiUrl: String,                 // payment.api-url (필수)
 *     val timeout: Duration = 3.seconds,  // payment.timeout: 3s (선택)
 *     val retry: Retry = Retry(),         // payment.retry.max-attempts ...
 * )
 * ```
 * 키 이름은 `api-url`, `apiUrl`, `API_URL` 을 모두 같은 것으로 본다.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Component
public annotation class ConfigurationProperties(val prefix: String)

/**
 * 생성자 파라미터에 설정 값을 넣는다. `${key}` 나 `${key:기본값}` 을 쓴다. 문자열 안에 섞어 쓸 수도 있다.
 * ```
 * class Greeter(@Value("\${app.greeting:hello}") val greeting: String)
 * ```
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class Value(val expression: String)

/**
 * 활성 프로필이 하나라도 맞을 때만 Vaxel을 등록한다. `!prod` 는 prod 가 아닐 때.
 * 클래스나 `@Vaxel` 메서드에 붙인다.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class Profile(vararg val value: String)

/**
 * 설정 값이 맞을 때만 Vaxel을 등록한다.
 * [havingValue] 를 비우면 값이 있고 `false` 가 아니면 맞다. [matchIfMissing] 은 키가 없을 때의 결과다.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class ConditionalOnProperty(
    val name: String,
    val havingValue: String = "",
    val matchIfMissing: Boolean = false,
)
