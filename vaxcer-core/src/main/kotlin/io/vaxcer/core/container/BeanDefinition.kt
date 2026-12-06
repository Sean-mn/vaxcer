package io.vaxcer.core.container

import kotlin.reflect.KClass

/**
 * 빈 하나를 만드는 방법. 리플렉션 기반 정의와 이후의 컴파일 타임 생성 정의가 같은 형태를 쓴다.
 */
public class BeanDefinition(
    public val name: String,
    public val type: KClass<*>,
    public val primary: Boolean = false,
    /** 사용자 빈이 같은 타입을 제공하면 버려지는 프레임워크 기본 빈. */
    public val fallback: Boolean = false,
    /** 오류 메시지에 쓰는 출처 설명. */
    public val source: String = type.qualifiedName ?: type.toString(),
    public val factory: (BeanResolver) -> Any,
) {
    internal var fallbackType: KClass<*> = type
        private set

    /** [fallbackFor] 타입의 사용자 빈이 있으면 이 기본 빈을 생략한다. */
    public constructor(
        name: String,
        type: KClass<*>,
        fallbackFor: KClass<*>,
        source: String,
        factory: (BeanResolver) -> Any,
    ) : this(name, type, fallback = true, source = source, factory = factory) {
        fallbackType = fallbackFor
    }

    override fun toString(): String = "'$name' ($source)"
}

/** 빈 팩토리가 의존성을 찾을 때 쓰는 인터페이스. */
public interface BeanResolver {
    public fun <T : Any> resolve(point: InjectionPoint<T>): T?
}

/**
 * 주입 지점 하나.
 * @property multiple true 면 [type] 의 모든 빈을 리스트로 받는다.
 * @property optional true 면 후보가 없을 때 null.
 * @property preferredName 후보가 여럿일 때 이름이 같은 빈을 고른다(파라미터 이름).
 */
public open class InjectionPoint<T : Any>(
    public val type: KClass<T>,
    public val qualifier: String? = null,
    public val multiple: Boolean = false,
    public val optional: Boolean = false,
    public val preferredName: String? = null,
    public val description: String = type.simpleName ?: type.toString(),
)
