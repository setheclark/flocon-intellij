plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=kotlin.time.ExperimentalTime",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi"
        )
        // This module compiles upstream Flocon sources, which this repo never changes: its warnings are not ours to fix
        suppressWarnings.set(true)
    }
}

sourceSets {
    main {
        kotlin {
            srcDir("${rootProject.projectDir}/flocon/upstream/FloconDesktop/data/core/src/commonMain/kotlin")
            exclude("**/DI.kt")
        }
    }
}

dependencies {
    api(project(":flocon:domain"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kermit)
    compileOnly(libs.paging.common)
}
