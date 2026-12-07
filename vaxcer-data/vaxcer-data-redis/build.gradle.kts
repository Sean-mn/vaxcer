// Redis (Lettuce 코루틴 API).
plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "Redis access through the Lettuce coroutine API"

dependencies {
    api(project(":vaxcer-core"))
    api(libs.lettuce.core)
    api(libs.coroutines.core)
    implementation(libs.coroutines.reactive)
    implementation(libs.slf4j.api)
}
