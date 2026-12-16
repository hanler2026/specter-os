plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.spectreos.admin"
    compileSdk = 35
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.spectreos.admin"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "1.3.0"

        buildConfigField("String", "SPECTRE_CLOUD_URL", "\"https://lvfgxjgzcrezybzsdnen.supabase.co\"")
        buildConfigField("String", "SPECTRE_CLOUD_KEY", "\"eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imx2Zmd4amd6Y3JlenlienNkbmVuIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTcwOTMyODAsImV4cCI6MjExMjY2OTI4MH0.U8N7F6ezvKqMf0YYrJ0cN2MlSMVGsCXJ4HvjC5xoqfk\"")
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("SPECTRE_KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("SPECTRE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SPECTRE_KEY_ALIAS")
                keyPassword = System.getenv("SPECTRE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
        }

        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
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
    testImplementation("junit:junit:4.13.2")
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
