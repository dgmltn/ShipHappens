plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

android {
    namespace = "com.dgmltn.shiphappens.android"
    compileSdk = providers.gradleProperty("shiphappens.compileSdk").get().toInt()
    defaultConfig {
        applicationId = "com.dgmltn.shiphappens"
        minSdk = providers.gradleProperty("shiphappens.minSdk").get().toInt()
        targetSdk = providers.gradleProperty("shiphappens.targetSdk").get().toInt()
        versionCode = providers.gradleProperty("shiphappens.versionCode").get().toInt()
        versionName = providers.gradleProperty("shiphappens.versionName").get()
    }

    // Release signing comes from the environment, which only the release workflow sets. Without
    // it, release builds come out unsigned.
    val keystore = providers.environmentVariable("ANDROID_KEYSTORE_FILE").orNull
    if (keystore != null) {
        signingConfigs {
            create("release") {
                storeFile = file(keystore)
                storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").get()
            }
        }
        buildTypes { getByName("release") { signingConfig = signingConfigs.getByName("release") } }
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(projects.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.splashscreen)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
}
