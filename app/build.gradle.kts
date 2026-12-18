plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room3)
}

android {
    namespace = "com.lumen.downloader"
    // Compose 1.13 exige compilar con la API 37.1 como mínimo
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.lumen.downloader"
        minSdk = 26
        targetSdk = 37
        versionCode = 41
        versionName = "0.23.1"
    }

    // Solo arm64-v8a: el de los teléfonos de los últimos años. Un único APK, más rápido de compilar.
    // (Para teléfonos viejos de 32 bits o emuladores, añade aquí "armeabi-v7a" o "x86_64".)
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a")
            isUniversalApk = false
        }
    }

    buildTypes {
        release {
            // Sin R8: youtubedl-android usa reflexión y aún no hay reglas keep probadas
            isMinifyEnabled = false
            // Para uso personal firmamos el release con la llave debug
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // Kotlin integrado usa este mismo nivel como jvmTarget
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    packaging {
        // Obligatorio para youtubedl-android: los .so deben extraerse al instalar
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

// El esquema de cada versión de la base de datos se guarda en app/schemas: sirve para migrar sin perder datos
room3 {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    // Motor de descarga: yt-dlp + Python + QuickJS + FFmpeg empaquetados para Android
    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)

    // Reproductor integrado: motor, sesión en segundo plano y superficie de video para Compose
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui.compose)

    // Biblioteca, favoritos y listas
    implementation(libs.androidx.room3.runtime)
    implementation(libs.androidx.sqlite.framework)
    implementation(libs.androidx.webkit)
    implementation(libs.mlkit.translate)
    // Reconocimiento de voz sin internet (Inglés con Netflix: sincronizar escuchando la película)
    implementation(libs.vosk.android)
    // "Explícame la frase": Claude Haiku 5.5 con la clave del usuario
    implementation(libs.anthropic.java)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    ksp(libs.androidx.room3.compiler)

    // Miniaturas (Coil 3 necesita el módulo de red aparte)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
}
