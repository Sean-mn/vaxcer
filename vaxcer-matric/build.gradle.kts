plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "HTTP, messaging and JVM metrics exported to Prometheus"

dependencies {
    api(project(":vaxcer-web"))
    implementation(project(":vaxcer-messaging"))
    api(platform(libs.prometheus.bom))
    api(libs.prometheus.core)
    implementation(libs.prometheus.formats)
    implementation(libs.prometheus.jvm)
}
