plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "Generated OpenAPI 3.1 documents, classpath JSON contracts, and Swagger UI"

dependencies {
    api(project(":vaxcer-web"))

    testImplementation(libs.mockk)
}
