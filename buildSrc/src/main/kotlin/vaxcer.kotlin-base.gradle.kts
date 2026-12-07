plugins {
    id("org.jetbrains.kotlin.jvm")
}

group = "io.github.tmp-it-play"
// 태그 배포 시 워크플로가 -PreleaseVersion으로 버전을 지정한다.
version = providers.gradleProperty("releaseVersion").get()

val libs = versionCatalogs.named("libs")

kotlin {
    jvmToolchain(25)
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict")
    }
}

dependencies {
    testImplementation(platform(libs.findLibrary("junit-bom").get()))
    testImplementation(libs.findLibrary("junit-jupiter").get())
    testImplementation(kotlin("test"))
    testRuntimeOnly(libs.findLibrary("junit-platform-launcher").get())
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // 멈춘 테스트가 빌드를 붙잡지 않도록 (테스트와 @BeforeAll 같은 생명주기 메서드 각각)
    systemProperty("junit.jupiter.execution.timeout.default", "2m")
}
