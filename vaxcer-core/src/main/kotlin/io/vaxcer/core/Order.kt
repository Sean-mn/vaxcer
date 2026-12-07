package io.vaxcer.core

/**
 * 같은 종류의 Vaxel(필터, 인터셉터 등)이 여럿일 때 실행 순서. 작을수록 먼저 실행된다. 기본값은 0.
 * 클래스에 [Order] 를 붙이거나 [Ordered] 를 구현한다. 둘 다 있으면 [Ordered] 가 우선한다.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class Order(val value: Int)

public interface Ordered {
    public val order: Int

    public companion object {
        public const val HIGHEST: Int = Int.MIN_VALUE
        public const val LOWEST: Int = Int.MAX_VALUE
        public const val DEFAULT: Int = 0

        public fun orderOf(instance: Any): Int =
            (instance as? Ordered)?.order
                ?: instance::class.java.getAnnotation(Order::class.java)?.value
                ?: DEFAULT
    }
}

/** [Ordered.orderOf] 기준으로 정렬한다. 순서가 같으면 원래 순서를 유지한다. */
public fun <T : Any> Iterable<T>.sortedByOrder(): List<T> = sortedBy { Ordered.orderOf(it) }
