plugins { id("vaxcer.kotlin-app") }
dependencies {
    implementation(platform(libs.spring.boot.bom))
    implementation(libs.spring.boot.starter.webflux)
    implementation(libs.kotlin.reflect)
    implementation(libs.coroutines.reactor)
}
application { mainClass.set("bench.WebfluxBenchKt") }
