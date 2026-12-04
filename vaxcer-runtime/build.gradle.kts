plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "vaxcer 런타임: 코루틴 디스패처와 블로킹 워커 풀"

dependencies {
    api(libs.coroutines.core)
    api(libs.coroutines.slf4j)
    api(libs.slf4j.api)

    testImplementation(libs.coroutines.test)
}
