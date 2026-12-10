package io.vaxcer

import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class FrameworkPropertiesTest {
    @Test
    fun `maps SSL properties only when enabled and hides secrets`() {
        val properties = SslProperties(enabled = true, keyStore = "/etc/tls/server.p12", keyStorePassword = "secret", privateKeyPassword = "secret")
        assertEquals(Path.of("/etc/tls/server.p12"), properties.toConfig()!!.keyStore)
        assertNull(properties.copy(enabled = false).toConfig())
        assertFalse(properties.toString().contains("secret"))
    }

    @Test
    fun `immediate shutdown skips the grace period and new server settings reach the config`() {
        val settings = VaxcerBuilder().apply {
            properties(
                "vaxcer.server.shutdown" to "immediate",
                "vaxcer.server.http2.max-concurrent-streams" to 8,
                "vaxcer.server.body-read-timeout" to "5s",
                "vaxcer.server.websocket.compression" to true,
                "vaxcer.server.multipart.max-file-size" to "1MB",
            )
        }.resolveSettings()
        assertEquals(Duration.ZERO, settings.shutdownGracePeriod)
        val config = settings.serverConfig(installHook = false)
        assertEquals(8, config.http2MaxConcurrentStreams)
        assertEquals(5.seconds, config.bodyReadTimeout)
        assertTrue(config.webSocketCompression)
        assertEquals(1024L * 1024, settings.multipart.maxFileSize)
        assertEquals(10.seconds, VaxcerBuilder().resolveSettings().shutdownGracePeriod)
    }
}
