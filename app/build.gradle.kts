plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.gangho.yujeon"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.gangho.yujeon"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "0.1-draft"
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
// 외부 라이브러리 없이 안드로이드 기본 Canvas만 사용
