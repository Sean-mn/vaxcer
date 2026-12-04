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
    "vaxcer-redis",
    "vaxcer-test",
    "vaxcer-ksp",
    "vaxcer-ksp-it",
    "samples:hello",
    "benchmarks:vaxcer-app",
    "benchmarks:ktor-app",
    "benchmarks:webflux-app",
    "benchmarks:runner",
)
