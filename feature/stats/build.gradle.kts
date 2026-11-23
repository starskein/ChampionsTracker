plugins {
    alias(libs.plugins.pokechampions.android.library)
    alias(libs.plugins.pokechampions.android.compose)
    alias(libs.plugins.pokechampions.android.hilt)
}

android {
    namespace = "com.pokechampions.tracker.feature.stats"
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.hilt.navigation.compose)
}
