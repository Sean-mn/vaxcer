plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "Request routing, annotated controllers, JSON binding, and an HTTP client"

dependencies {
    api(project(":vaxcer-core"))
    api(project(":vaxcer-runtime"))
    api(libs.coroutines.core)
    api(platform(libs.jackson.bom))
    api(libs.jackson.databind)
    api(libs.jackson.module.kotlin)
    implementation(libs.slf4j.api)
    // Bean Validation 은 선택 기능: 사용자가 hibernate-validator 를 추가하면 켜진다.
    compileOnly(libs.jakarta.validation.api)

    testImplementation(libs.coroutines.test)
}
