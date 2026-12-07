package io.vaxcer.core

import io.vaxcer.core.container.VaxelContainer
import java.util.ServiceLoader

/**
 * 클래스패스에 있으면 시작 시 자동으로 적용되는 확장 모듈 (vaxcer-data, vaxcer-data-redis 등).
 * `META-INF/services/io.vaxcer.core.VaxcerModule` 에 구현 클래스를 적는다.
 *
 * 모듈은 보통 설정(`container.environment`)을 보고 필요한 Vaxel을 fallback 으로 등록한다.
 * 사용자가 같은 타입의 Vaxel을 만들면 모듈의 Vaxel은 빠진다.
 */
public interface VaxcerModule {
    public val name: String

    public fun configure(container: VaxelContainer)

    public companion object {
        public fun discover(classLoader: ClassLoader = Thread.currentThread().contextClassLoader ?: VaxcerModule::class.java.classLoader): List<VaxcerModule> =
            ServiceLoader.load(VaxcerModule::class.java, classLoader).toList().sortedBy { it.name }
    }
}
