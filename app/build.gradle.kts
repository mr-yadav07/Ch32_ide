plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseStoreFilePath = providers.environmentVariable("CH32_RELEASE_STORE_FILE").orNull
val releaseStorePassword = providers.environmentVariable("CH32_RELEASE_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("CH32_RELEASE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("CH32_RELEASE_KEY_PASSWORD").orNull
val releaseSigningValues = listOf(releaseStoreFilePath, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
val releaseSigningConfigured = releaseSigningValues.all { !it.isNullOrBlank() }
require(releaseSigningConfigured || releaseSigningValues.all { it.isNullOrBlank() }) {
    "Set all four CH32_RELEASE_* signing variables, or leave all four unset for an unsigned release build."
}
if (releaseSigningConfigured) {
    require(file(requireNotNull(releaseStoreFilePath)).isFile) {
        "CH32_RELEASE_STORE_FILE does not point to an existing keystore file."
    }
}
android {
    namespace = "com.ch32studio"
    compileSdk = 35
    defaultConfig {
        applicationId = "in.ch32studio"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("boolean", "CH32V003_ONLY", "false")
    }
    signingConfigs {
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = file(requireNotNull(releaseStoreFilePath))
                storePassword = requireNotNull(releaseStorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
            }
        }
    }
    buildTypes {
        getByName("release") {
            if (releaseSigningConfigured) signingConfig = signingConfigs.getByName("release")
        }
        create("v003f4p6") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".v003f4p6"
            versionNameSuffix = "-v003f4p6"
            buildConfigField("boolean", "CH32V003_ONLY", "true")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            matchingFallbacks += listOf("debug")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets {
        getByName("main") { jniLibs.srcDir("src/main/jniLibs") }
    }
    packaging {
        jniLibs { useLegacyPackaging = true }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
