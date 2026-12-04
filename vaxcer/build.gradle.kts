// 사용자가 추가하는 단일 의존성: io.github.tmp-it-play:vaxcer
plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "vaxcer 프레임워크 단일 의존성: 코어, 웹, Netty 서버를 함께 가져온다"

dependencies {
    api(project(":vaxcer-core"))
    api(project(":vaxcer-runtime"))
    api(project(":vaxcer-web"))
    api(project(":vaxcer-transport-netty"))
    implementation(libs.slf4j.api)
    // server.transport=auto 가 바로 native transport 를 쓰도록 주요 플랫폼의 native 라이브러리를 함께 넣는다 (각 100KB 안팎)
    runtimeOnly(platform(libs.netty.bom))
    runtimeOnly(variantOf(libs.netty.native.epoll) { classifier("linux-x86_64") })
    runtimeOnly(variantOf(libs.netty.native.epoll) { classifier("linux-aarch_64") })
    runtimeOnly(variantOf(libs.netty.native.kqueue) { classifier("osx-aarch_64") })
    runtimeOnly(variantOf(libs.netty.native.kqueue) { classifier("osx-x86_64") })

    compileOnly(libs.jakarta.validation.api)

    testImplementation(libs.coroutines.test)
    testImplementation(libs.hibernate.validator)
    testImplementation(project(":vaxcer-data"))
    testImplementation(project(":vaxcer-redis"))
    testImplementation(libs.r2dbc.postgresql)
    testImplementation(platform(libs.testcontainers.bom))
    testImplementation(libs.testcontainers.core)
}
