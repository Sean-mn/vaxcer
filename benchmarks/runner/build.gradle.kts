plugins { id("vaxcer.kotlin-app") }
dependencies {
    implementation(platform(libs.netty.bom))
    implementation(libs.netty.codec.http)
    implementation(libs.netty.transport)
}
application { mainClass.set("bench.RunnerKt") }

// ./gradlew :benchmarks:runner:bench installs the three apps and benchmarks them in sequence.
tasks.register<JavaExec>("bench") {
    dependsOn(":benchmarks:vaxcer-app:installDist", ":benchmarks:ktor-app:installDist", ":benchmarks:webflux-app:installDist")
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("bench.RunnerKt")
    workingDir = rootProject.projectDir
    args = (project.findProperty("benchArgs") as String?)?.split(" ") ?: emptyList()
}
