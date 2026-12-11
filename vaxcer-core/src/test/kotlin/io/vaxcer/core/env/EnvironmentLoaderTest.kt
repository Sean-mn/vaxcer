package io.vaxcer.core.env

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.InputStream
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class EnvironmentLoaderTest {
    @TempDir
    lateinit var directory: Path

    data class Endpoint(val port: Int)

    @Test
    fun `when TOML contains tables and arrays then binding preserves structure and quoted keys`() {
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
    fun `when several profiles define a property then the later profile wins even for an empty list`() {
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
    fun `when a TOML key occurs twice then the error identifies the file and line`() {
        val error = assertFailsWith<ConfigurationException> {
            load("application.toml" to "port = 80\nport = 81")
        }
        assertContains(error.message.orEmpty(), "classpath:application.toml")
        assertContains(error.message.orEmpty(), "line 2")
    }

    @Test
    fun `when a TOML map key contains brackets then representable keys survive and invalid keys report their location`() {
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

    @Test
    fun `when an override is literal then direct and embedded reads preserve its value`() {
        val literal = "prefix-\${other}-\${"
        val key = "client.options.sasl.config"
        val env = load(
            "application.toml" to """alias = 'header=${'$'}{client.options.sasl.config}'""",
            overrides = mapOf(key to literal, "other" to "expanded"),
            literalOverrideKeys = setOf(key),
        )

        assertEquals(literal, env[key])
        assertEquals(literal, env.property<String>(key))
        assertEquals(listOf(literal), env.property<List<String>>(key))
        assertEquals(mapOf("sasl.config" to literal), env.property<Map<String, String>>("client.options"))
        assertEquals("header=$literal", env["alias"])
    }

    private fun load(
        vararg files: Pair<String, String>,
        overrides: Map<String, String> = emptyMap(),
        literalOverrideKeys: Set<String> = emptySet(),
    ): Environment {
        val resources = files.toMap()
        val loader = object : ClassLoader(null) {
            override fun getResourceAsStream(name: String): InputStream? = resources[name]?.trimIndent()?.byteInputStream()
        }
        return EnvironmentLoader(
            overrides = overrides,
            classLoader = loader,
            workingDirectory = directory,
            systemProperties = emptyMap(),
            environmentVariables = emptyMap(),
        ).load(literalOverrideKeys)
    }
}
