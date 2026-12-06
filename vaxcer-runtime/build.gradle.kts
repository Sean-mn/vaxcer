plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "Request context for Kotlin coroutines and a dispatcher for blocking calls"

dependencies {
    api(libs.coroutines.core)
    api(libs.coroutines.slf4j)
    api(libs.slf4j.api)

    testImplementation(libs.coroutines.test)
}
