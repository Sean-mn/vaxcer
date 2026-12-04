plugins {
    id("vaxcer.kotlin-app")
    id("com.google.devtools.ksp")
    alias(libs.plugins.graalvm.native)
}

dependencies {
    implementation(project(":vaxcer"))
    ksp(project(":vaxcer-ksp")) // 빈 정의를 컴파일 시점에 만든다 (선택)
    runtimeOnly(libs.logback.classic)

    testImplementation(project(":vaxcer-test"))
}

application {
    mainClass.set("io.vaxcer.samples.hello.HelloApplicationKt")
}

// 네이티브 이미지: GRAALVM_HOME 이 GraalVM 을 가리키게 하고 ./gradlew :samples:hello:nativeCompile
graalvmNative {
    toolchainDetection.set(false)
    binaries.named("main") {
        imageName.set("hello")
        mainClass.set("io.vaxcer.samples.hello.HelloApplicationKt")
    }
}
