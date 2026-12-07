package io.vaxcer.core.env

/** A named collection of flat properties with keys such as `a.b[0].c`. */
public class PropertySource(public val name: String, public val properties: Map<String, String>) {
    override fun toString(): String = "$name (${properties.size})"
}

/** Indicates invalid configuration during startup. */
public class ConfigurationException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
