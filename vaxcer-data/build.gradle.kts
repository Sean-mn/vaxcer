// PostgreSQL / MySQL / MariaDB 비동기 접근 (R2DBC). 사용할 DB 의 R2DBC 드라이버를 함께 추가한다.
plugins {
    id("vaxcer.kotlin-library")
    id("vaxcer.publish")
}

description = "SQL access to PostgreSQL, MySQL, and MariaDB through R2DBC"

dependencies {
    api(project(":vaxcer-core"))
    api(libs.r2dbc.spi)
    api(libs.coroutines.core)
    implementation(libs.r2dbc.pool)
    implementation(libs.coroutines.reactive)
    implementation(libs.slf4j.api)
}
