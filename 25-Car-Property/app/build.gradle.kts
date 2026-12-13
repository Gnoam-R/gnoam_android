import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.gnoam.carproperty"
    compileSdk = 35

    // SDK 의 platforms/android-35/optional/android.car.jar 를 "컴파일에만" 쓴다.
    // 실행 시에는 차량(Automotive) 기기의 시스템이 가진 구현이 쓰이므로 APK 에 넣지 않는다.
    useLibrary("android.car")

    defaultConfig {
        applicationId = "com.gnoam.carproperty"
        // 30: Car.createCar(context, handler, timeout, listener) 오버로드와 CAR_WAIT_TIMEOUT_* 가 API 30(Android 11)부터 있다.
        // optional 라이브러리라 lint 가 API 레벨을 검사해 주지 않으므로 직접 맞춰야 한다.
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)

    testImplementation(libs.junit)
}
