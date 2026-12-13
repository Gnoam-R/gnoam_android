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
rootProject.name = "AIDL-Service-Broadcast"
// api    : 서버·클라이언트가 공유하는 .aidl 인터페이스와 Parcelable (라이브러리)
// server : AIDL 서비스를 제공하는 앱 (별도 APK = 별도 프로세스)
// client : 서비스에 bind 해서 원격 메서드를 호출하는 앱
include(":api", ":server", ":client")
