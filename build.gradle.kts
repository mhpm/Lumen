// AGP 9 trae Kotlin integrado: ya no se aplica org.jetbrains.kotlin.android.
// El plugin de Compose fija además la versión del compilador de Kotlin.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.androidx.room3) apply false
}
