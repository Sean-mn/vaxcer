// 사용자가 추가하는 단일 의존성: io.github.tmp-it-play:vaxcer
plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "A coroutine-based web framework for Kotlin with an embedded Netty server"

dependencies {
    api(project(":vaxcer-core"))
    api(project(":vaxcer-runtime"))
    api(project(":vaxcer-web"))
    implementation(libs.slf4j.api)

    implementation(platform(libs.netty.bom))
    implementation(libs.netty.codec.http)
    implementation(libs.netty.transport)
    compileOnly(libs.netty.classes.epoll)
    compileOnly(libs.netty.classes.kqueue)
    compileOnly(libs.netty.classes.io.uring)
    // vaxcer.server.transport=auto 가 바로 native transport 를 쓰도록 주요 플랫폼의 native 라이브러리를 함께 넣는다 (각 100KB 안팎)
    runtimeOnly(variantOf(libs.netty.native.epoll) { classifier("linux-x86_64") })
    runtimeOnly(variantOf(libs.netty.native.epoll) { classifier("linux-aarch_64") })
    runtimeOnly(variantOf(libs.netty.native.kqueue) { classifier("osx-aarch_64") })
    runtimeOnly(variantOf(libs.netty.native.kqueue) { classifier("osx-x86_64") })

    compileOnly(libs.jakarta.validation.api)
}
