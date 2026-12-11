package io.vaxcer.core.env

import org.slf4j.LoggerFactory
import org.tomlj.Toml
import org.tomlj.TomlArray
import org.tomlj.TomlTable
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

/**
 * Loads an [Environment] from these sources, in descending order of priority:
 *
 * 1. [overrides] supplied by the application
 * 2. System properties (`-Dvaxcer.server.port=9090`)
 * 3. Environment variables (`VAXCER_SERVER_PORT=9090`)
 * 4. Profile files `application-{profile}.toml` (later profiles take precedence)
 * 5. `application.toml`
 *
 * Each file is read from the classpath, then `./`, then `./config/`. Later locations take precedence.
 * Active profiles combine [profiles] with `vaxcer.profiles.active`, supplied as an array or a comma-separated string.
 */
public class EnvironmentLoader(
    private val overrides: Map<String, String> = emptyMap(),
    private val profiles: List<String> = emptyList(),
    private val classLoader: ClassLoader = Thread.currentThread().contextClassLoader ?: EnvironmentLoader::class.java.classLoader,
    private val workingDirectory: Path = Path.of("").toAbsolutePath(),
    private val systemProperties: Map<String, String> = System.getProperties().stringPropertyNames().associateWith { System.getProperty(it) },
    private val environmentVariables: Map<String, String> = System.getenv(),
) {
    public fun load(): Environment = load(emptySet())

    /** Uses the values of these exact [overrides] keys verbatim, including when other properties reference them. */
    public fun load(literalOverrideKeys: Set<String>): Environment {
        val high = listOf(
            PropertySource("overrides", overrides, literalOverrideKeys),
            PropertySource("system properties", systemProperties),
            PropertySource("environment variables", mapEnvironment()),
        )
        val base = configFiles("application.toml")

        val probe = Environment(high + base.asReversed(), emptyList(), environmentVariables)
        val configured = probe.property<List<String>>(PROFILES_KEY).orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        val active = (profiles + configured).distinct()

        val profileFiles = active.flatMap { configFiles("application-$it.toml") }
        val sources = high + profileFiles.asReversed() + base.asReversed()
        val loaded = (base + profileFiles).map { it.name }
        log.info("Configuration files: {}, active profiles: {}", loaded.ifEmpty { listOf("none") }, active.ifEmpty { listOf("none") })
        return Environment(sources, active, environmentVariables)
    }

    private fun mapEnvironment(): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for ((name, value) in environmentVariables) {
            PropertyKeys.fromEnvironmentVariable(name)?.let { result[it] = value }
        }
        return result
    }

    /** Returns sources in ascending order of priority. */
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
            throw ConfigurationException("Cannot read configuration file '$name': ${e.message}", e)
        }
        return PropertySource(name, properties)
    }

    private fun flatten(prefix: String, value: Any, into: MutableMap<String, String>) {
        when (value) {
            is TomlTable -> for ((key, item) in value.entrySet()) {
                // Preserve TOML keys with path separators as single map keys.
                val segment = if (key.isEmpty() || '.' in key || '[' in key) {
                    require(']' !in key) {
                        "TOML key '$key' cannot be represented as one configuration path segment (${value.inputPositionOf(listOf(key))})"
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
