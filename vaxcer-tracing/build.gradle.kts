plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "OpenTelemetry tracing for HTTP requests and WebClient calls"

dependencies {
    api(project(":vaxcer-web"))
    api(platform(libs.opentelemetry.bom))
    api(libs.opentelemetry.api)
    implementation(libs.opentelemetry.extension.kotlin)

    testImplementation(libs.opentelemetry.sdk.testing)
    testImplementation(libs.coroutines.test)
}
