package io.vaxcer.core.container.scanning

import io.vaxcer.core.Component
import io.vaxcer.core.Service
import io.vaxcer.core.container.ComponentScanner
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ComponentScannerTest {
    @Service class OrderService
    @Component interface OrderClient
    @Component abstract class AbstractOrder
    @Component inner class OrderLine

    private val scanPackage = javaClass.packageName

    @Test
    fun `메타 어노테이션이 붙은 구체 클래스를 찾는다`() {
        assertEquals(listOf(OrderService::class), ComponentScanner.scan(scanPackage))
    }

    @Test
    fun `지정한 어노테이션이 붙은 인터페이스만 찾는다`() {
        assertEquals(listOf(OrderClient::class), ComponentScanner.interfacesAnnotatedWith(Component::class, arrayOf(scanPackage)))
    }
}
