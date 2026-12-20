// Zelfde toolchain als Prisma42 (home-hub/android): AGP 9.4 met ingebouwde Kotlin, gepind op 2.4.20 (Jellyfin SDK 1.9 vraagt Kotlin 2.4).
buildscript {
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.20")
    }
}
plugins {
    id("com.android.application") version "9.4.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20" apply false
}
