// Redis (Lettuce 코루틴 API).
plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "vaxcer Redis: Lettuce 코루틴 API"

dependencies {
    api(project(":vaxcer-core"))
    api(libs.lettuce.core)
    api(libs.coroutines.core)
    implementation(libs.coroutines.reactive)
    implementation(libs.slf4j.api)

    testImplementation(libs.coroutines.test)
    testImplementation(platform(libs.testcontainers.bom))
    testImplementation(libs.testcontainers.core)
    testImplementation(libs.testcontainers.junit)
    testRuntimeOnly(libs.logback.classic)
}
