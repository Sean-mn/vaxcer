// 사용: plugins { id("com.google.devtools.ksp") }  dependencies { ksp("io.github.tmp-it-play:vaxcer-ksp") }
plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "vaxcer KSP 프로세서: 빈 정의, 핸들러 호출 코드, 네이티브 이미지 메타데이터 생성"

dependencies {
    implementation(libs.ksp.api)
}
