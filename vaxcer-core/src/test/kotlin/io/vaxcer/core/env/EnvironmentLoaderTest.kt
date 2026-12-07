package io.vaxcer.core.env

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class EnvironmentLoaderTest {
    @TempDir
    lateinit var directory: Path

    data class Endpoint(val port: Int)

    @Test
    fun `binds TOML tables and arrays and preserves quoted dotted keys`() {
        val env = load("application.toml" to """
            [vaxcer.data.kafka.producer-properties]
            "compression.type" = "lz4"
            [pools."eu.west"]
            port = 9092
            [[endpoints]]
            port = 80
            [[endpoints]]
            port = 443
            [app]
            greeting = "port=${'$'}{endpoints[1].port}"
        """)

        assertEquals(mapOf("compression.type" to "lz4"), env.property<Map<String, String>>("vaxcer.data.kafka.producer-properties"))
        assertEquals(mapOf("eu.west" to Endpoint(9092)), env.property<Map<String, Endpoint>>("pools"))
        assertEquals(listOf(Endpoint(80), Endpoint(443)), env.property<List<Endpoint>>("endpoints"))
        assertEquals("port=443", env["app.greeting"])
    }

    @Test
    fun `later profiles take precedence and an empty array clears the default list`() {
        val env = load(
            "application.toml" to """
                names = ["base"]
                endpoints = [{ port = 80 }]
                vaxcer.profiles.active = ["prod", "local"]
            """,
            "application-prod.toml" to "stage = 'production'",
            "application-local.toml" to """
                names = []
                endpoints = []
                stage = "local"
            """,
        )

        assertEquals(listOf("prod", "local"), env.activeProfiles)
        assertEquals("local", env["stage"])
        assertEquals(emptyList(), env.property<List<String>>("names"))
        assertEquals(emptyList(), env.property<List<Endpoint>>("endpoints"))
    }

    @Test
    fun `reads only TOML files and prefers the external config directory`() {
        val config = Files.createDirectory(directory.resolve("config"))
        Files.writeString(directory.resolve("application.toml"), "port = 9000\nhost = 'localhost'")
        Files.writeString(config.resolve("application.toml"), "port = 9100")
        Files.writeString(config.resolve("application-dev.yaml"), "old-profile-key: value")

        val env = load(
            "application.toml" to "port = 8000\nhost = 'example.org'\nvaxcer.profiles.active = 'dev'",
            "application.yml" to "old-base-key: value",
        )

        assertEquals("9100", env["port"])
        assertEquals("localhost", env["host"])
        assertNull(env["old-base-key"])
        assertNull(env["old-profile-key"])
    }

    @Test
    fun `reports the file and position of a duplicate TOML key`() {
        val error = assertFailsWith<ConfigurationException> {
            load("application.toml" to "port = 80\nport = 81")
        }
        assertContains(error.message.orEmpty(), "classpath:application.toml")
        assertContains(error.message.orEmpty(), "line 2")
    }

    @Test
    fun `preserves special map keys and reports the position of unrepresentable keys`() {
        val env = load("application.toml" to """
            [labels]
            "" = "empty"
            "a[b" = "opening"
            "a]b" = "closing"
        """)
        assertEquals(
            mapOf("" to "empty", "a[b" to "opening", "a]b" to "closing"),
            env.property<Map<String, String>>("labels"),
        )
        val error = assertFailsWith<ConfigurationException> {
            load("application.toml" to "[labels]\n\"items[0]\" = \"literal\"")
        }
        assertContains(error.message.orEmpty(), "classpath:application.toml")
        assertContains(error.message.orEmpty(), "items[0]")
        assertContains(error.message.orEmpty(), "line 2")
    }

    private fun load(vararg files: Pair<String, String>): Environment {
        val resources = files.toMap()
        val loader = object : ClassLoader(null) {
            override fun getResourceAsStream(name: String): InputStream? = resources[name]?.trimIndent()?.byteInputStream()
        }
        return EnvironmentLoader(
            classLoader = loader,
            workingDirectory = directory,
            systemProperties = emptyMap(),
            environmentVariables = emptyMap(),
        ).load()
    }
}
