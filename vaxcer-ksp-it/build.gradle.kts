// vaxcer-ksp 를 실제로 적용해서 생성 코드와 리플렉션 경로가 같은 결과를 내는지 확인한다.
plugins {
    id("vaxcer.kotlin-base")
    id("com.google.devtools.ksp")
}

dependencies {
    implementation(project(":vaxcer"))
    ksp(project(":vaxcer-ksp"))

    testImplementation(project(":vaxcer-test"))
    testRuntimeOnly(libs.logback.classic)
}
