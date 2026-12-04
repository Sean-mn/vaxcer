import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
}

group = "io.github.tmp-it-play"
// 릴리스는 -PreleaseVersion=0.1.0 처럼 넘긴다 (태그 워크플로가 태그에서 읽는다)
version = providers.gradleProperty("releaseVersion").getOrElse("0.1.0-SNAPSHOT")

val libs = versionCatalogs.named("libs")

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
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
