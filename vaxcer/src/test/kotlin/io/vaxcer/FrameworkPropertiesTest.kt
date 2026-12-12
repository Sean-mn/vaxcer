package io.vaxcer

import io.vaxcer.core.env.Environment
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class FrameworkPropertiesTest {
    @Test
    fun `when TLS is enabled then settings expose the key store and mask passwords`() {
        val properties = SslProperties(enabled = true, keyStore = "/etc/tls/server.p12", keyStorePassword = "secret", privateKeyPassword = "secret")
        assertEquals(Path.of("/etc/tls/server.p12"), properties.toConfig()!!.keyStore)
        assertNull(properties.copy(enabled = false).toConfig())
        assertFalse(properties.toString().contains("secret"))
    }

    @Test
    fun `when immediate shutdown is configured then only a builder override grants a grace period`() {
        val server = ServerProperties(shutdown = ShutdownMode.IMMEDIATE)
        val builder = VaxcerBuilder()
        fun settings() = VaxcerBuilder.Settings(Environment.empty(), server, builder, BlockingProperties())

        assertEquals(Duration.ZERO, settings().shutdownGracePeriod)
        builder.shutdownGracePeriod = 3.seconds
        assertEquals(3.seconds, settings().shutdownGracePeriod)
    }
}
