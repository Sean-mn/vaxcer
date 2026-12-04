plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "vaxcer 코어: DI 컨테이너, 설정 바인딩, 환경"

dependencies {
    api(libs.kotlin.reflect)
    implementation(libs.classgraph)
    implementation(libs.snakeyaml.engine)
    implementation(libs.slf4j.api)
}
