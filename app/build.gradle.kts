import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing lives outside the repository; without the file the release APK stays unsigned.
val signingFile = file(
    System.getenv("MEDIATEKA_KEYSTORE_PROPERTIES")
        ?: "${System.getProperty("user.home")}/.android/mediateka-auto.properties",
)
val signing = signingFile.takeIf { it.isFile }?.let { source ->
    Properties().apply { source.inputStream().use(::load) }
}

android {
    namespace = "app.mediaauto"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "app.mediaauto"
        minSdk = 28
        targetSdk = 36
        // GitHub Actions numbers every build; 100 keeps them above the ones released by hand.
        val build = System.getenv("APP_BUILD")?.toInt() ?: 0
        versionCode = 100 + build
        versionName = "1.2.$build"
    }
    signingConfigs {
        if (signing != null) {
            create("release") {
                storeFile = signingFile.absoluteFile.parentFile.resolve(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures {
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    implementation("androidx.media3:media3-ui:1.11.2")
    implementation("androidx.activity:activity:1.13.1")
    implementation("androidx.core:core:1.17.0")
    // 2026.12.00 brings material3 1.5.0, the first stable one with the Expressive components.
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
