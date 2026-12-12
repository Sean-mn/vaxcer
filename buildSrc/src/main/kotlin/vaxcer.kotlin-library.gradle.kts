import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    id("vaxcer.kotlin-base")
    `java-library`
}

kotlin {
    // Require explicit declarations for all public framework APIs.
    explicitApi()

    // Compare the public ABI with the dump in api/. Run updateKotlinAbi after an intended API change.
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {}
}
