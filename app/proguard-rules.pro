# Project specific ProGuard / R8 rules for Release builds

# Keep Room database & DAO generated classes
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Keep ML Kit Text Recognition (Latin + Korean)
-keep class com.google.mlkit.vision.text.** { *; }
-dontwarn com.google.mlkit.vision.text.**

# Keep Kotlin Serialization / Data models used in JSON backup
-keep class com.pokechampions.tracker.core.model.** { *; }

# Keep Hilt / Dagger generated factories
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
