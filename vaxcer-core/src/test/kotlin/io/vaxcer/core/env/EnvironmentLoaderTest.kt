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
    fun `TOML 표와 배열을 바인딩하고 따옴표로 묶은 점 키를 보존한다`() {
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
    fun `뒤 프로필의 값이 우선하고 빈 배열은 기본 목록을 지운다`() {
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
    fun `TOML 파일만 읽고 외부 config 디렉터리의 값이 우선한다`() {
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
    fun `TOML 중복 키를 읽으면 파일 이름과 위치를 보고한다`() {
        val error = assertFailsWith<ConfigurationException> {
            load("application.toml" to "port = 80\nport = 81")
        }
        assertContains(error.message.orEmpty(), "classpath:application.toml")
        assertContains(error.message.orEmpty(), "line 2")
    }

    @Test
    fun `TOML 맵에서 특수 키를 보존하고 표현할 수 없는 키는 위치를 보고한다`() {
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
