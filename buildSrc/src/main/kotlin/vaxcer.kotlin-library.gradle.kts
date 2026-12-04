plugins {
    id("vaxcer.kotlin-base")
    `java-library`
}

kotlin {
    // 프레임워크 공개 API 는 전부 명시적으로 선언한다.
    explicitApi()
}
