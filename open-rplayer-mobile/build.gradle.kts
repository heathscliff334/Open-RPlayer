buildscript {
    // AGP compiles Kotlin itself; this only picks the compiler version, which the Compose plugin has to match.
    dependencies { classpath(libs.kotlin.gradle.plugin) }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
