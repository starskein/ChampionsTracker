plugins {
    alias(libs.plugins.pokechampions.android.library)
    alias(libs.plugins.pokechampions.android.hilt)
    alias(libs.plugins.pokechampions.android.room)
}

android {
    namespace = "com.pokechampions.tracker.core.database"
}

dependencies {
    implementation(projects.core.model)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    testImplementation(libs.room.testing)
}
