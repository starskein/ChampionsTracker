plugins {
    alias(libs.plugins.pokechampions.android.library)
}

android {
    namespace = "com.pokechampions.tracker.core.capture"
}

dependencies {
    api(projects.core.model)
    implementation(projects.core.designsystem)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.timber)

    testImplementation(libs.junit)
}
