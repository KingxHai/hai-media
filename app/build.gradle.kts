import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Upload-sleutel voor Google Play (alleen op de buildmachine, nooit in git). Wachtwoorden blijven in dit bestand:
// storeFile, storePassword, keyAlias, keyPassword. Een relatief storeFile-pad geldt t.o.v. de map van het bestand.
val uploadKeyFile = File(System.getProperty("user.home"), ".config/hai-media/upload-keystore.properties")
val uploadKey: Properties? = uploadKeyFile.takeIf { it.isFile }?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }

android {
    namespace = "nl.haidonovan.haimedia"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "nl.haidonovan.haimedia"
        minSdk = 29          // Android 10+ (ook oudere Android TV-boxen)
        targetSdk = 36
        versionCode = 86
        versionName = "0.15.35"
        // Broncode (GPL-3.0); getoond in Ik → Over → Open-sourcelicenties. Repo is privé tot de Play-release.
        buildConfigField("String", "SOURCE_URL", "\"https://github.com/KingxHai/hai-media\"")
    }

    signingConfigs {
        // Play: upload-sleutel als het bestand er is, anders valt de play-release terug op de debug-sleutel
        // (dan bouwt hij nog wel, maar zo'n AAB kan niet naar Play).
        if (uploadKey != null) create("upload") {
            val path = uploadKey.getProperty("storeFile")
            storeFile = File(path).let { if (it.isAbsolute) it else File(uploadKeyFile.parentFile, path) }
            storePassword = uploadKey.getProperty("storePassword")
            keyAlias = uploadKey.getProperty("keyAlias")
            keyPassword = uploadKey.getProperty("keyPassword")
        }
    }

    // Twee kanalen, zelfde applicationId. Ze zijn verschillend ondertekend (direct = debug-sleutel, Play = Googles app-
    // signing-sleutel), dus wisselen van kanaal kan NIET over elkaar heen: eerst verwijderen (app-gegevens weg). Die debug-
    // sleutel + dezelfde pakketnaam als de Play-app zijn ook waarom Play Protect bij direct-updates "onveilig" meldt
    // (2026-12-02: Hai houdt het zo).
    //  - direct: APK via de Home Hub met in-app updater (src/direct)
    //  - play:   Google Play, geen updater (src/play: lege stubs, manifest haalt de permissie weg)
    // Beide kanalen: telefoon + Android TV (leanback-ingang + banner in src/main sinds 2026-12-02)
    flavorDimensions += "channel"
    productFlavors {
        create("direct") {
            dimension = "channel"
            // In-app updater: adres van de versie-info staat lokaal in ~/.gradle/gradle.properties (haimedia.updateUrl),
            // niet in git. Leeg = updater uit (bv. bij een build uit de openbare broncode).
            val updateUrl = providers.gradleProperty("haimedia.updateUrl").orNull.orEmpty()
            buildConfigField("String", "UPDATE_URL", "\"$updateUrl\"")
            // Bestaande direct-installaties zijn met ~/.android/debug.keystore ondertekend: NOOIT wisselen, anders geen updates
            signingConfig = signingConfigs.getByName("debug")
        }
        create("play") {
            dimension = "channel"
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
            // AAB: Play maakt per toestel een split-APK met alleen de eigen ABI, dus extra ABI's kosten de gebruiker
            // niets. arm64 + armv7 (telefoons) + x86_64 (Chromebooks, emulators). 32-bit x86 niet: geen echte toestellen meer.
            // Geldt ook voor play-debug (dus x86_64 in de emulator werkt).
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        release {
            // Klein en snel: R8 haalt ongebruikte code weg (103 → ~18 MB). Regels in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Alleen telefoonprocessors; met -PwithX86 ook x86_64 (om de release-build in de emulator te testen).
            // De play-flavor voegt x86_64 altijd toe (AGP neemt de vereniging van flavor- en buildType-filters).
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
                if (project.hasProperty("withX86")) abiFilters += "x86_64"
            }
            // Ondertekenen per kanaal: zie productFlavors (direct = debug-sleutel, play = upload-sleutel)
        }
    }

    packaging {
        jniLibs {
            // libass (ass-kt) en libmpv leveren allebei libc++_shared.so. Die van libmpv is nieuwer en nodig
            // (from_chars); libass werkt ook met die nieuwere. libmpv staat daarom vóór ass in de dependencies.
            pickFirsts += "**/libc++_shared.so"
            // Native libs gecomprimeerd in de APK (libmpv + FFmpeg: arm 60 → 28 MB). Kleinere download via de
            // updater; Android pakt ze bij installatie uit (kost ~60 MB opslag op het toestel).
            useLegacyPackaging = true
        }
    }

    // Unit tests draaien in het Nederlands (de verwachte teksten in de tests zijn Nederlands)
    testOptions {
        unitTests.all {
            it.systemProperty("user.language", "nl")
            it.systemProperty("user.country", "NL")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    // Play: native libs ongecomprimeerd in de AAB. Play comprimeert de download zelf, en ongecomprimeerd hoeft
    // Android ze niet uit te pakken (scheelt ~60 MB opslag). Direct houdt useLegacyPackaging (kleinere APK-download).
    onVariants(selector().withFlavor("channel" to "play")) { v ->
        v.packaging.jniLibs.useLegacyPackaging.set(false)
    }
}

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.compose.tooling.preview)
    debugImplementation(libs.compose.tooling)
    testImplementation("org.json:json:20260814") // org.json is in unit tests anders een lege stub

    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.palette)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.media3.cast)
    implementation(libs.media3.ffmpeg)
    implementation(libs.libmpv)  // vóór ass: zijn libc++_shared.so moet winnen (zie packaging)
    implementation(libs.ass.media)
    implementation(libs.ass.kt)

    implementation(libs.jellyfin.core)
    implementation(libs.slf4j.api)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.youtube.player)

    testImplementation(libs.junit)
    // Alleen Google Play: om een beoordeling vragen (Play In-App Review). Het direct-kanaal heeft dit niet.
    "playImplementation"(libs.play.review)
}
