// Top-level build file. 공통 플러그인은 여기서 선언만 하고(apply false) 각 모듈에서 적용합니다.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
