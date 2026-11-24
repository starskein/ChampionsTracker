plugins {
    alias(libs.plugins.pokechampions.android.application)
    alias(libs.plugins.pokechampions.android.compose)
    alias(libs.plugins.pokechampions.android.hilt)
}

android {
    namespace = "com.pokechampions.tracker"

    defaultConfig {
        applicationId = "com.pokechampions.tracker"
        versionCode = 1
        versionName = "0.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(projects.core.capture)
    implementation(projects.core.recognition)
    implementation(projects.core.overlay)
    implementation(projects.feature.onboarding)
    implementation(projects.feature.tracker)
    implementation(projects.feature.history)
    implementation(projects.feature.stats)
    implementation(projects.feature.team)
    implementation(projects.feature.settings)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.timber)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.ui.test.junit4)
}
