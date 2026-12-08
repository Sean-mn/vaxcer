// Test dependency: testImplementation("io.github.vaxcer:vaxcer-test")
plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "JUnit Jupiter extension and HTTP client for testing vaxcer applications"

dependencies {
    api(project(":vaxcer"))
    api(platform(libs.junit.bom))
    api(libs.junit.jupiter.api)
}
