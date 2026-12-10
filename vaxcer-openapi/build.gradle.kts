plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "OpenAPI 3.1 document generated from annotated controllers"

dependencies {
    api(project(":vaxcer-web"))

    testImplementation(libs.coroutines.test)
}
