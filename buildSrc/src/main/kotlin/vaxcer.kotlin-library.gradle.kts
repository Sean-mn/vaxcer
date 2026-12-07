plugins {
    id("vaxcer.kotlin-base")
    `java-library`
}

kotlin {
    // Require explicit declarations for all public framework APIs.
    explicitApi()
}
