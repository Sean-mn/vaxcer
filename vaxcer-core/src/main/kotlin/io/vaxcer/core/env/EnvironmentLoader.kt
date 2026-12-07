package io.vaxcer.core.env

import org.slf4j.LoggerFactory
import org.tomlj.Toml
import org.tomlj.TomlArray
import org.tomlj.TomlTable
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

/**
 * 설정을 읽어 [Environment] 를 만든다. 우선순위(높은 것부터):
 *
 * 1. [overrides] (코드에서 넘긴 값)
 * 2. 시스템 프로퍼티 (`-Dvaxcer.server.port=9090`)
 * 3. 환경변수 (`VAXCER_SERVER_PORT=9090`)
 * 4. 프로필 파일 `application-{profile}.toml` (뒤에 오는 프로필이 우선)
 * 5. `application.toml`
 *
 * 각 파일은 classpath, `./`, `./config/` 순서로 읽고 뒤의 것이 우선한다.
 * 활성 프로필은 [profiles]와 설정 `vaxcer.profiles.active` (배열 또는 쉼표 구분 문자열)를 합친 것이다.
 */
public class EnvironmentLoader(
    private val overrides: Map<String, String> = emptyMap(),
    private val profiles: List<String> = emptyList(),
    private val classLoader: ClassLoader = Thread.currentThread().contextClassLoader ?: EnvironmentLoader::class.java.classLoader,
    private val workingDirectory: Path = Path.of("").toAbsolutePath(),
    private val systemProperties: Map<String, String> = System.getProperties().stringPropertyNames().associateWith { System.getProperty(it) },
    private val environmentVariables: Map<String, String> = System.getenv(),
) {
    public fun load(): Environment {
        val high = listOf(
            PropertySource("코드", overrides),
            PropertySource("시스템 프로퍼티", systemProperties),
            PropertySource("환경변수", mapEnvironment()),
        )
        val base = configFiles("application.toml")

        val probe = Environment(high + base.asReversed(), emptyList(), environmentVariables)
        val configured = probe.property<List<String>>(PROFILES_KEY).orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        val active = (profiles + configured).distinct()

        val profileFiles = active.flatMap { configFiles("application-$it.toml") }
        val sources = high + profileFiles.asReversed() + base.asReversed()
        val loaded = (base + profileFiles).map { it.name }
        log.info("설정 파일: {}, 활성 프로필: {}", loaded.ifEmpty { listOf("없음") }, active.ifEmpty { listOf("없음") })
        return Environment(sources, active, environmentVariables)
    }

    private fun mapEnvironment(): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for ((name, value) in environmentVariables) {
            PropertyKeys.fromEnvironmentVariable(name)?.let { result[it] = value }
        }
        return result
    }

    /** 낮은 우선순위부터. */
    private fun configFiles(name: String): List<PropertySource> = buildList {
        classLoader.getResourceAsStream(name)?.use { add(parse("classpath:$name", it)) }
        for (directory in listOf(workingDirectory, workingDirectory.resolve("config"))) {
            val file = directory.resolve(name)
            if (Files.isRegularFile(file)) Files.newInputStream(file).use { add(parse(file.toString(), it)) }
        }
    }

    private fun parse(name: String, input: InputStream): PropertySource {
        val properties = LinkedHashMap<String, String>()
        try {
            val document = Toml.parse(input)
            require(!document.hasErrors()) { document.errors().joinToString("\n") }
            flatten("", document, properties)
        } catch (e: Exception) {
            throw ConfigurationException("설정 파일 '$name' 을 읽을 수 없습니다: ${e.message}", e)
        }
        return PropertySource(name, properties)
    }

    private fun flatten(prefix: String, value: Any, into: MutableMap<String, String>) {
        when (value) {
            is TomlTable -> for ((key, item) in value.entrySet()) {
                // 경로 구분자가 들어간 TOML 키도 하나의 맵 키로 유지한다.
                val segment = if (key.isEmpty() || '.' in key || '[' in key) {
                    require(']' !in key) {
                        "TOML 키 '$key'를 설정 경로의 한 이름으로 표현할 수 없습니다 (${value.inputPositionOf(listOf(key))})"
                    }
                    "[$key]"
                } else key
                flatten(if (prefix.isEmpty()) segment else "$prefix.$segment", item, into)
            }
            is TomlArray -> {
                if (value.isEmpty) into[prefix] = ""
                for (index in 0 until value.size()) flatten("$prefix[$index]", value[index], into)
            }
            else -> into[prefix] = value.toString()
        }
    }

    public companion object {
        public const val PROFILES_KEY: String = "vaxcer.profiles.active"
        private val log = LoggerFactory.getLogger(EnvironmentLoader::class.java)
    }
}
