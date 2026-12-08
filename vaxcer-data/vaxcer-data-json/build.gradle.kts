plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "Jackson JSON column mapping for Vaxcer Data"

dependencies {
    api(project(":vaxcer-data"))
    api(platform(libs.jackson.bom))
    api(libs.jackson.databind)
    implementation(libs.jackson.module.kotlin)
}
