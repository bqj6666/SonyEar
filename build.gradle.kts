buildscript {
    dependencies {
        // Align Kotlin Gradle plugin version with kotlin-stdlib / serialization under AGP 9.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21" apply false
}

tasks.register<Delete>("clean") {
    delete(layout.buildDirectory)
}
