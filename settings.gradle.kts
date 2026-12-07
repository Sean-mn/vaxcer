rootProject.name = "vaxcer"

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

include(
    "vaxcer",
    "vaxcer-core",
    "vaxcer-runtime",
    "vaxcer-web",
    "vaxcer-transport-netty",
    "vaxcer-data",
    "vaxcer-data:vaxcer-data-kafka",
    "vaxcer-data:vaxcer-data-kafka-projection",
    "vaxcer-data:vaxcer-data-redis",
    "vaxcer-messaging",
    "vaxcer-matric",
    "vaxcer-security",
    "vaxcer-test",
    "vaxcer-ksp",
    "samples:hello",
    "benchmarks:vaxcer-app",
    "benchmarks:ktor-app",
    "benchmarks:webflux-app",
    "benchmarks:runner",
)
