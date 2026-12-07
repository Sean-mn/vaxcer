plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "Bearer JWT authentication and route authorization for Vaxcer"

dependencies {
    api(project(":vaxcer-web"))
    implementation(libs.nimbus.jose.jwt)
}
