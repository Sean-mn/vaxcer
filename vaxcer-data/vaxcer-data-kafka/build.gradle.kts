plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "Kafka producer and consumer support for Vaxcer"

dependencies {
    api(project(":vaxcer-core"))
    api(project(":vaxcer-messaging"))
    api(libs.kafka.clients)
    implementation(libs.coroutines.core)
    implementation(libs.slf4j.api)
}
