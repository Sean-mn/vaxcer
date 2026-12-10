package io.vaxcer

import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class FrameworkPropertiesTest {
    @Test
    fun `maps SSL properties only when enabled and hides secrets`() {
        val properties = SslProperties(enabled = true, keyStore = "/etc/tls/server.p12", keyStorePassword = "secret", privateKeyPassword = "secret")
        assertEquals(Path.of("/etc/tls/server.p12"), properties.toConfig()!!.keyStore)
        assertNull(properties.copy(enabled = false).toConfig())
        assertFalse(properties.toString().contains("secret"))
    }
}
