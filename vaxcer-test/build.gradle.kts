// 테스트용 의존성: testImplementation("io.github.tmp-it-play:vaxcer-test")
plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "vaxcer 테스트 지원: JUnit 확장과 테스트 클라이언트"

dependencies {
    api(project(":vaxcer"))
    api(platform(libs.junit.bom))
    api(libs.junit.jupiter.api)

    testRuntimeOnly(libs.logback.classic)
}
