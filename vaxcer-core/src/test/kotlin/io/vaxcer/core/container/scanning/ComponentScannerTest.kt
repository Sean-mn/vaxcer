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
    fun `finds concrete classes with a meta-annotated stereotype`() {
        assertEquals(listOf(OrderService::class), ComponentScanner.scan(scanPackage))
    }

    @Test
    fun `finds only interfaces marked with the requested annotation`() {
        assertEquals(listOf(OrderClient::class), ComponentScanner.interfacesAnnotatedWith(Component::class, arrayOf(scanPackage)))
    }
}
