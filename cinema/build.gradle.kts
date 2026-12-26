plugins {
    alias(libs.plugins.kotlin.serialization)
    id("kotlin")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(libs.ktor.serialization.json)
    testImplementation(libs.junit)
}
