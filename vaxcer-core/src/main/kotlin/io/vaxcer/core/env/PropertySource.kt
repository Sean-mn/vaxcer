package io.vaxcer.core.env

/** 이름이 붙은 평면 설정 모음. 키는 `a.b[0].c` 형태다. */
public class PropertySource(public val name: String, public val properties: Map<String, String>) {
    override fun toString(): String = "$name (${properties.size})"
}

/** 설정이 잘못되었을 때. 시작 시점에 던져진다. */
public class ConfigurationException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
