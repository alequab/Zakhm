import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Kept outside the project so the signing key can never be committed.
val signing = Properties().apply {
    val file = File(System.getProperty("user.home"), ".secrets/android-apps/zakhm/signing.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// Google Play forbids an app from it to update itself, so -PzakhmPlayBuild=true leaves the updater out.
val playBuild = providers.gradleProperty("zakhmPlayBuild").getOrElse("false") == "true"

android {
    namespace = "app.zakhm"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.zakhm"
        minSdk = 26
        targetSdk = 36
        versionCode = 30
        val debugBuild = providers.gradleProperty("zakhmDebugBuild").getOrElse("false") == "true"
        versionName = "1.8.0" + if (debugBuild) "-debug" else ""
        check(!(playBuild && debugBuild)) { "The debug build carries a key, so it can't go to Google Play." }

        val server = providers.gradleProperty("zakhmUpdateUrl").getOrElse("").trim().trimEnd('/')
        buildConfigField("boolean", "PLAY_BUILD", playBuild.toString())
        buildConfigField("String", "UPDATE_URL", if (playBuild) "\"\"" else "\"$server\"")
        buildConfigField("String", "REPORTS_URL", if (server.isEmpty()) "\"\"" else "\"$server/metrics\"")
        buildConfigField("boolean", "DEBUG_BUILD", debugBuild.toString())
        buildConfigField("String", "UPDATE_CHANNEL", if (debugBuild) "\"DEBUG\"" else "\"STABLE\"")
        val debugKey = if (debugBuild) providers.gradleProperty("zakhmDebugKey").getOrElse("") else ""
        buildConfigField("String", "DEBUG_KEY", "\"$debugKey\"")
    }

    signingConfigs {
        if (!signing.isEmpty) {
            create("release") {
                storeFile = File(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (playBuild) proguardFiles("proguard-play.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    if (!playBuild) {
        for (type in listOf("debug", "release")) sourceSets.getByName(type).manifest.srcFile("src/updater/AndroidManifest.xml")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            test.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 3)
            test.systemProperty("replayFile", providers.gradleProperty("replayFile").getOrElse(""))
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.0")
    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.car.app:app-projected:1.7.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation(platform("androidx.compose:compose-bom:2026.09.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.16")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
