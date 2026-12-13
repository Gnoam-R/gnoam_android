pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "BLE"
// common     : 두 앱이 공유하는 UUID 와 값 인코딩 (Android 라이브러리, JVM 테스트 가능)
// peripheral : 광고(advertise) + GATT 서버 앱
// central    : 스캔 + GATT 클라이언트 앱
include(":common", ":peripheral", ":central")
