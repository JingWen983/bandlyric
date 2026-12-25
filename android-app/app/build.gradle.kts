plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val ksFilePath: String? = System.getenv("BANDLYRIC_KS_FILE")
val ksPass: String? = System.getenv("BANDLYRIC_KS_PASS")
val ksAlias: String = System.getenv("BANDLYRIC_KS_ALIAS") ?: "bandlyric"
val hasExternalSigning: Boolean =
    !ksFilePath.isNullOrBlank() && !ksPass.isNullOrBlank() && file(ksFilePath).exists()

android {
    namespace = "com.bandlyric.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bandlyric.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.6.0"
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
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
