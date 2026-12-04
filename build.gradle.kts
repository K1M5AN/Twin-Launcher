// Android Gradle plugin 9 has Kotlin built in (no separate Kotlin plugin needed).
// We only pin the Kotlin version here so the build runs well on Java 25.
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.20")
    }
}

plugins {
    id("com.android.application") version "9.5.1" apply false
}
