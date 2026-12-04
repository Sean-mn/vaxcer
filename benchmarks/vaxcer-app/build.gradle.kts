plugins { id("vaxcer.kotlin-app") }
dependencies {
    implementation(project(":vaxcer"))
    runtimeOnly(libs.logback.classic)
}
application { mainClass.set("bench.VaxcerBenchKt") }
