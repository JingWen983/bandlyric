plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val ksFilePath: String? = System.getenv("BANDLYRIC_KS_FILE")
val ksPass: String? = System.getenv("BANDLYRIC_KS_PASS")
val ksAlias: String = System.getenv("BANDLYRIC_KS_ALIAS") ?: "bandlyric"
val hasExternalSigning: Boolean =
    !ksFilePath.isNullOrBlank() && !ksPass.isNullOrBlank() && file(ksFilePath).exists()

@Suppress("UnstableApiUsage")
android {
    namespace = "com.bandlyric.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.bandlyric.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 25
        versionName = "0.9.9"
    }

    signingConfigs {
        if (hasExternalSigning) {
            create("unified") {
                storeFile = file(ksFilePath!!)
                storePassword = ksPass
                keyAlias = ksAlias
                keyPassword = ksPass
            }
        }
    }

    buildTypes {
        debug {
            if (hasExternalSigning) {
                signingConfig = signingConfigs.getByName("unified")
            }
        }
        release {
            isMinifyEnabled = false
            if (hasExternalSigning) {
                signingConfig = signingConfigs.getByName("unified")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:0.9.5-rc06")
}
