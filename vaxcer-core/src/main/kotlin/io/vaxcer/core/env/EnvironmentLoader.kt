package io.vaxcer.core.env

import org.slf4j.LoggerFactory
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

/**
 * 설정을 읽어 [Environment] 를 만든다. 우선순위(높은 것부터):
 *
 * 1. [overrides] (코드에서 넘긴 값)
 * 2. 시스템 프로퍼티 (`-Dserver.port=9090`)
 * 3. 환경변수 (`SERVER_PORT=9090`)
 * 4. 프로필 파일 `application-{profile}.yml` (뒤에 오는 프로필이 우선)
 * 5. `application.yml`
 *
 * 각 파일은 classpath, `./`, `./config/` 순서로 읽고 뒤의 것이 우선한다. `.yml` 과 `.yaml` 을 모두 찾는다.
 * 활성 프로필은 [profiles] 와 설정 `vaxcer.profiles.active` (쉼표 구분)를 합친 것이다.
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
        val base = configFiles("application")

        val probe = Environment(high + base.asReversed(), emptyList(), environmentVariables)
        val configured = probe[PROFILES_KEY].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val active = (profiles + configured).distinct()

        val profileFiles = active.flatMap { configFiles("application-$it") }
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
    private fun configFiles(baseName: String): List<PropertySource> {
        val sources = ArrayList<PropertySource>()
        for (extension in EXTENSIONS) {
            classLoader.getResourceAsStream("$baseName.$extension")?.use { sources += parse("classpath:$baseName.$extension", it) }
        }
        for (directory in listOf(workingDirectory, workingDirectory.resolve("config"))) {
            for (extension in EXTENSIONS) {
                val file = directory.resolve("$baseName.$extension")
                if (Files.isRegularFile(file)) Files.newInputStream(file).use { sources += parse(file.toString(), it) }
            }
        }
        return sources
    }

    private fun parse(name: String, input: InputStream): PropertySource {
        val properties = LinkedHashMap<String, String>()
        try {
            val documents = Load(LoadSettings.builder().setLabel(name).build()).loadAllFromInputStream(input)
            for (document in documents) flatten("", document, properties)
        } catch (e: Exception) {
            throw ConfigurationException("설정 파일 '$name' 을 읽을 수 없습니다: ${e.message}", e)
        }
        return PropertySource(name, properties)
    }

    private fun flatten(prefix: String, value: Any?, into: MutableMap<String, String>) {
        when (value) {
            null -> Unit
            is Map<*, *> -> for ((k, v) in value) {
                val key = k?.toString() ?: continue
                flatten(if (prefix.isEmpty()) key else "$prefix.$key", v, into)
            }
            is List<*> -> value.forEachIndexed { index, item -> flatten("$prefix[$index]", item, into) }
            else -> if (prefix.isNotEmpty()) into[prefix] = value.toString()
        }
    }

    public companion object {
        public const val PROFILES_KEY: String = "vaxcer.profiles.active"
        private val EXTENSIONS = listOf("yml", "yaml")
        private val log = LoggerFactory.getLogger(EnvironmentLoader::class.java)
    }
}
