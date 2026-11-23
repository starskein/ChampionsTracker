plugins {
    alias(libs.plugins.pokechampions.android.library)
    alias(libs.plugins.pokechampions.android.hilt)
}

android {
    namespace = "com.pokechampions.tracker.core.data"
}

dependencies {
    api(projects.core.model)
    implementation(projects.core.common)
    implementation(projects.core.database)
    implementation(projects.core.datastore)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}
