# gnoam_android

안드로이드 핵심 주제마다 **독립 예제 프로젝트 하나와 설명 README 하나**를 차근차근 쌓아 가는 저장소입니다.
계획과 로드맵은 [docs/PRD.md](docs/PRD.md)에 있습니다.

## 목차 (학습 순서)

| # | 주제 | 폴더 | 상태 |
|---|---|---|---|
| 01 | Handler / Looper / Message | [01-Handler-Looper](01-Handler-Looper) | ✅ 완료 |
| 02 | Coroutine 기초 | [02-Coroutine-Basics](02-Coroutine-Basics) | ✅ 완료 |
| 03 | LiveData | [03-LiveData](03-LiveData) | ✅ 완료 |
| 04 | ViewModel Factory (+ Retrofit/Room) | [04-ViewModel-Factory](04-ViewModel-Factory) | ✅ 완료 |
| 05 | Kotlin Flow (+ Retrofit/Room) | [05-Kotlin-Flow](05-Kotlin-Flow) | ✅ 완료 |
| 06 | AIDL · Bound Service · BroadcastReceiver | [06-AIDL-Service-Broadcast](06-AIDL-Service-Broadcast) | ✅ 완료 |
| 07 | MVVM 패턴화 (Activity 하나 → ViewModel · Repository) | [07-MVVM](07-MVVM) | ✅ 완료 |
| 08 | Kotlin Flow 적용 (LiveData → StateFlow, 검색) | [08-Flow](08-Flow) | ✅ 완료 |
| 09 | Flow 테스트 (runTest, Turbine) | [09-Flow-Test](09-Flow-Test) | ✅ 완료 |
| 19 | BLE — Peripheral · Central · GATT | [19-BLE](19-BLE) | ✅ 완료 |
| 25 | Android Automotive 차량 속성 (CarPropertyManager, 주행 중 UX 제한) | [25-Car-Property](25-Car-Property) | ✅ 완료 |
| 20~27 | BLE 보안, Binder 심화, AOSP 포팅 실습 등 (25 제외) | [조사 문서](docs/research/roadmap-gaps.md) | 예정 |

번호는 주제 ID입니다(학습 순서와 다를 수 있음). AOSP 포팅은 [리서치 문서](docs/research/aosp-porting.md)로 먼저 정리했습니다.

## 공통 환경

모든 예제 프로젝트는 같은 툴체인과 같은 `gradle/libs.versions.toml`을 씁니다. 버전을 바꿀 때는 **모든 프로젝트에 똑같이** 반영합니다.

| 항목 | 버전 |
|---|---|
| Gradle wrapper | 8.11.1 |
| Android Gradle Plugin | 8.9.2 |
| Kotlin | 2.1.20 |
| compileSdk / targetSdk / minSdk | 35 / 35 / 24 (25는 Automotive 전용, Car API 때문에 minSdk 30) |
| JVM target | 17 (Android Studio 내장 JBR 21로 빌드) |

## 실행 방법

각 폴더(`NN-Topic/`)가 독립된 Gradle 프로젝트입니다. Android Studio에서 **그 폴더 하나만** 열면 됩니다.
06은 `06-AIDL-Service-Broadcast/AIDL`을 엽니다. 19는 `19-BLE`(모듈 common / peripheral / central)를 엽니다. 25는 차량(Automotive) 기기나 에뮬레이터에서만 실행됩니다.

```bash
cd 01-Handler-Looper && ./gradlew assembleDebug
```

단위 테스트(02~05, 07~09, 19, 25):

```bash
cd 05-Kotlin-Flow && ./gradlew testDebugUnitTest
```

터미널에서 빌드할 때는 `ANDROID_HOME`을 설정하거나 각 프로젝트에 `local.properties`(`sdk.dir=...`)를 둡니다. `local.properties`는 git에 올리지 않습니다.

## 새 주제를 추가할 때

1. 새 폴더 `NN-Topic/`를 만들고, 다른 프로젝트에서 `gradle/`, `gradlew*`, `gradle.properties`, `build.gradle.kts`, `settings.gradle.kts`를 복사합니다.
2. README는 [PRD §5 템플릿](docs/PRD.md#5-주제-readme-템플릿-aidl-readme를-확장)의 7개 절(개념 / Setting / 구현 단계 / 실행 결과 / 이슈 / 면접 포인트 / 참고)로 씁니다.
3. 완료 기준은 [PRD §8](docs/PRD.md#8-완료-정의-주제-1개-기준-dod)을 따릅니다.
