package io.vaxcer.netty

import io.vaxcer.web.server.SslConfig
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.absolutePathString
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SslContextsTest {
    @TempDir
    lateinit var dir: Path

    /** Creates a self-signed key store with the JDK keytool, because the JDK has no public certificate API. */
    private fun keyStore(): Path {
        val store = dir.resolve("server.p12")
        val keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").absolutePathString()
        val process = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "server", "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=localhost",
            "-validity", "1", "-storetype", "PKCS12", "-keystore", store.absolutePathString(), "-storepass", "secret", "-keypass", "secret",
        ).redirectErrorStream(true).start()
        assertTrue(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0, process.inputStream.bufferedReader().readText())
        return store
    }

    @Test
    fun `builds a server context from a key store and offers h2 through ALPN`() {
        val config = SslConfig(keyStore = keyStore(), keyStorePassword = "secret", protocols = listOf("TLSv1.3"))
        val context = SslContexts.create(config, http2 = true)
        assertTrue(context.isServer)
        assertEquals(listOf("h2", "http/1.1"), context.applicationProtocolNegotiator().protocols())
        assertEquals(emptyList(), SslContexts.create(config, http2 = false).applicationProtocolNegotiator().protocols())
    }

    @Test
    fun `fails when the key store password is wrong`() {
        assertFailsWith<java.io.IOException> { SslContexts.create(SslConfig(keyStore = keyStore(), keyStorePassword = "wrong"), http2 = false) }
    }
}
