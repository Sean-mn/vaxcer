plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "Netty-based HTTP/1.1 server for vaxcer"

dependencies {
    api(project(":vaxcer-web"))
    api(project(":vaxcer-runtime"))
    implementation(platform(libs.netty.bom))
    implementation(libs.netty.codec.http)
    implementation(libs.netty.transport)
    implementation(libs.slf4j.api)
    // native transport: 클래스만 컴파일에 쓴다. 사용자가 OS 에 맞는 native 의존성을 추가하면 켜진다.
    compileOnly(platform(libs.netty.bom))
    compileOnly(libs.netty.classes.epoll)
    compileOnly(libs.netty.classes.kqueue)
    compileOnly(libs.netty.classes.io.uring)

    testImplementation(libs.coroutines.test)
    testRuntimeOnly(libs.logback.classic)
    testImplementation(platform(libs.netty.bom))
    testRuntimeOnly(variantOf(libs.netty.native.kqueue) { classifier("osx-aarch_64") })
    testRuntimeOnly(variantOf(libs.netty.native.kqueue) { classifier("osx-x86_64") })
    testRuntimeOnly(variantOf(libs.netty.native.epoll) { classifier("linux-x86_64") })
    testRuntimeOnly(variantOf(libs.netty.native.epoll) { classifier("linux-aarch_64") })
}
