plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.miletrack.app"
    compileSdk = 36

    defaultConfig {
        // Changed from com.miletrack.app with the LocalMiles rename, before the Play launch.
        // The Kotlin package (namespace) keeps the old name; only the installed app ID changed.
        applicationId = "me.crcdigital.localmiles"
        minSdk = 26
        targetSdk = 36
        // Every GitHub build gets a higher versionCode than the last (the workflow run number),
        // so a new APK always installs over the old one as an update. Local builds use a low
        // number and can't replace a GitHub build; build releases on GitHub.
        val ciBuild = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        val versionBase = providers.gradleProperty("miletrack.versionBase").getOrElse("1.9")
        versionCode = if (ciBuild != null) 1000 + ciBuild else 100
        versionName = if (ciBuild != null) "$versionBase.$ciBuild" else "$versionBase-local"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // LocalMiles Pro. Test builds keep every Pro feature unlocked; set
        // miletrack.proUnlockedForTesting=false in gradle.properties for the Play Store launch.
        buildConfigField(
            "boolean",
            "PRO_UNLOCKED_FOR_TESTING",
            providers.gradleProperty("miletrack.proUnlockedForTesting").getOrElse("true"),
        )
        // Buying on crcdigital.me and entering an unlock code; off until the website is ready.
        buildConfigField(
            "boolean",
            "PRO_WEB_CODES_ENABLED",
            providers.gradleProperty("miletrack.proWebCodes").getOrElse("false"),
        )
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    // GitHub builds sign with the shared key (MILETRACK_KEYSTORE, written by the workflow) so every
    // APK installs over the last one. Without it (local builds) the normal debug key is used.
    val sharedKeystore = System.getenv("MILETRACK_KEYSTORE")?.takeIf { it.isNotBlank() }
    if (sharedKeystore != null) {
        signingConfigs.getByName("debug") {
            storeFile = file(sharedKeystore)
            storeType = "pkcs12"
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    // Google Play upload key (Play App Signing re-signs for users). The GitHub workflow writes it
    // from the UPLOAD_KEYSTORE_BASE64 / UPLOAD_KEYSTORE_PASSWORD secrets; without them the Play
    // bundle is left unsigned and the workflow stops before uploading.
    val uploadKeystore = System.getenv("MILETRACK_UPLOAD_KEYSTORE")?.takeIf { it.isNotBlank() }
    val uploadPassword = System.getenv("MILETRACK_UPLOAD_PASSWORD").orEmpty()
    if (uploadKeystore != null) {
        signingConfigs.create("upload") {
            storeFile = file(uploadKeystore)
            storeType = "pkcs12"
            storePassword = uploadPassword
            keyAlias = "upload"
            keyPassword = uploadPassword
        }
    }

    buildTypes {
        debug {
            // Sideload build: texts emergency contacts directly (SEND_SMS).
            buildConfigField("boolean", "SIDELOAD", "true")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            buildConfigField("boolean", "SIDELOAD", "true")
        }
        // Google Play build (./gradlew bundlePlay). Same app, minus permissions Play restricts:
        // src/play/AndroidManifest.xml removes SEND_SMS and REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        // so "I need help" opens the messaging app with the text ready instead of sending it.
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "SIDELOAD", "false")
            // Play buyers must actually purchase Pro; never ship the testing unlock to the store.
            buildConfigField("boolean", "PRO_UNLOCKED_FOR_TESTING", "false")
            // Unlock codes bought outside Google Play fall under Play's Payments policy; keep them
            // out of the store build unless that is cleared first.
            buildConfigField("boolean", "PRO_WEB_CODES_ENABLED", "false")
            signingConfig = signingConfigs.findByName("upload")
            // Put symbol tables for the map library's native code in the bundle, so Play Console
            // can show readable native crash reports. (No deobfuscation file: code isn't minified.)
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Robolectric downloads its Android jars itself. Maven Central often rate limits CI
                // (HTTP 429), so use Google's mirror of it.
                it.systemProperty("robolectric.dependency.repo.id", "google-maven-central")
                it.systemProperty(
                    "robolectric.dependency.repo.url",
                    "https://maven-central.storage-download.googleapis.com/maven2",
                )
                // ./gradlew testDebugUnitTest -Pscreenshots=true renders app screenshots to build/screenshots.
                it.systemProperty("miletrack.screenshots", providers.gradleProperty("screenshots").getOrElse("false"))
                it.systemProperty("miletrack.screenshotDir", layout.buildDirectory.dir("screenshots").get().asFile.path)
                // The screenshot test needs the debug-only Compose test activity,
                // and is only run on request (-Pscreenshots=true), so normal builds skip it entirely.
                val wantScreenshots = providers.gradleProperty("screenshots").getOrElse("false") == "true"
                if (!it.name.contains("Debug") || !wantScreenshots) it.exclude("**/screenshots/AppScreenshotsTest*")
            }
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    // Newer than the copy osmdroid/accompanist pull in; Activity Result APIs need Fragment 1.3+.
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.4")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")

    implementation("com.google.accompanist:accompanist-permissions:0.36.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.osmdroid:osmdroid-android:6.1.18")
    // Map drawing for OpenFreeMap's free vector maps (no account, no usage limits).
    implementation("org.maplibre.gl:android-sdk:12.3.1")
    // Google Play in-app purchase for LocalMiles Pro (one-time product "miletrack_pro", kept from before the rename).
    implementation("com.android.billingclient:billing:8.0.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.room:room-testing:2.6.1")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
}