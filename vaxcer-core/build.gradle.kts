plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "Dependency injection, application profiles, and configuration property binding"

dependencies {
    api(libs.kotlin.reflect)
    implementation(libs.classgraph)
    implementation(libs.snakeyaml.engine)
    implementation(libs.slf4j.api)
}
