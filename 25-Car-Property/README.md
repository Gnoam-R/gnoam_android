# 25. Android Automotive 차량 속성 — CarPropertyManager · VHAL · 주행 중 UX 제한

> 차량용 Android(Android Automotive OS)에서 **차속, 기어, 배터리 같은 차량 값**을 앱이 읽고 구독합니다. 앱은 `Car` → `CarPropertyManager`를 거쳐 VHAL(Vehicle HAL) 속성을 봅니다. Pleos 에뮬레이터(Android 14 automotive)에서 값을 실제로 바꿔 가며 확인했고, **주행 중에는 앱 화면이 막히는 것**(UX 제한)과 이를 푸는 `distractionOptimized` 선언까지 재현했습니다.

| 주차 중: 한 번 읽기 | 주행 중(50km/h, D): 구독 이벤트 |
|---|---|
| ![read](docs/images/04-read-after-permission.png) | ![driving](docs/images/07-driving-optimized.png) |

## 0. 이 예제에서 하는 작업

| 순서 | 작업 | 파일 |
|---|---|---|
| 1 | `android.car` 라이브러리를 컴파일에만 연결 | `app/build.gradle.kts` |
| 2 | Automotive 전용 설치 + 차량 권한 선언 (normal / dangerous) | `AndroidManifest.xml` |
| 3 | 다룰 속성 목록, 값 표시(단위·enum), 구독 주기 결정 + 테스트 | `VehicleProperties.kt`, `VehiclePropertiesTest.kt` |
| 4 | `Car.createCar`로 Car 서비스 연결 | `MainActivity.kt` |
| 5 | `getCarPropertyConfig`로 속성 정보(변경 방식, 타입, 주기 범위) 보기 | `MainActivity.kt` |
| 6 | `getProperty`로 한 번 읽기, 예외별 처리 | `MainActivity.kt` |
| 7 | dangerous 권한(`CAR_SPEED`, `CAR_ENERGY`) 런타임 요청 | `MainActivity.kt` |
| 8 | `registerCallback`으로 구독, 해제 | `MainActivity.kt` |
| 9 | 에뮬레이터에서 기어·차속 바꾸기 (Pleos Virtual Console) | — |
| 10 | 주행 중 화면 차단과 `distractionOptimized` | `AndroidManifest.xml` |

```
25-Car-Property/
├── app/build.gradle.kts            useLibrary("android.car"), minSdk 30
└── app/src/main/
    ├── AndroidManifest.xml         automotive 필수, 차량 권한 5개, distractionOptimized
    └── java/com/gnoam/carproperty/
        ├── VehicleProperties.kt    ← 속성 목록, format(), subscribeRate()  (JVM 테스트 대상)
        └── MainActivity.kt         ← Car 연결, config, 읽기, 권한, 구독
```

## 1. 개념

### 앱에서 차량까지

```
앱 ── CarPropertyManager ──(Binder)── car_service (CarPropertyService)
                                          │  권한 확인, 구독 주기 조정, 이벤트 분배
                                          ▼
                                   VHAL  android.hardware.automotive.vehicle.IVehicle/default  (AIDL HAL)
                                          ▼
                                   차량 네트워크 (CAN, 이더넷, ...). 이 에뮬레이터는 DDS 브리지 + 가상 콘솔
```

- 앱은 VHAL에 직접 붙지 않습니다. 항상 `car_service`를 거치고, 권한 확인도 거기서 합니다.
- 이 기기에서 `adb shell service list`로 `car_service: [android.car.ICar]`와 `android.hardware.automotive.vehicle.IVehicle/default`(AIDL VHAL)를 확인했습니다. VHAL이 HIDL에서 AIDL로 바뀐 흐름은 [AOSP 포팅 조사](../docs/research/aosp-porting.md)에 있습니다.

### 속성(property) 하나가 가진 것

| 항목 | 뜻 | 예 (이 기기에서 확인) |
|---|---|---|
| ID | 속성 번호. 타입·영역 정보가 비트로 들어 있음 | `PERF_VEHICLE_SPEED = 0x11600207` |
| area | 좌석·문처럼 여러 위치가 있는 속성의 위치. 전역 속성은 0 | 이 예제의 속성은 모두 영역 1개 |
| 변경 방식 | **STATIC**(안 바뀜) / **ON_CHANGE**(바뀔 때만) / **CONTINUOUS**(주기적으로) | 제조사=STATIC, 기어=ON_CHANGE, 차속=CONTINUOUS |
| 주기 범위 | CONTINUOUS의 허용 주기 | 차속 10~20Hz, 배터리 1~100Hz |
| 권한 | 읽기·쓰기 권한 | 차속=`CAR_SPEED`, 기어=`CAR_POWERTRAIN` |

### 차량 권한의 두 등급 (이 기기의 `dumpsys package permission`으로 확인)

| 권한 | 보호 수준 | 권한 그룹 | 이 예제에서 읽는 속성 |
|---|---|---|---|
| `CAR_INFO` | normal | — | 제조사, 모델 |
| `CAR_POWERTRAIN` | normal | — | 기어, 주차 브레이크, 시동 상태 |
| `CAR_EXTERIOR_ENVIRONMENT` | normal | — | 야간 모드 |
| `CAR_SPEED` | **dangerous** | **위치**(`android.permission-group.LOCATION`) | 차속 |
| `CAR_ENERGY` | **dangerous** | 차량 정보(`CAR_MONITORING`) | 배터리 잔량 |

- normal은 설치하면 자동으로 허용되고, dangerous는 사용자에게 물어야 합니다.
- **차속이 위치 그룹**이라 권한 대화상자에 "위치 정보에 액세스"라고 나옵니다(Step 7 스크린샷). 속도로 이동 경로를 짐작할 수 있기 때문입니다.

## 2. Setting

### 2-1. android.car 라이브러리

📁 `app/build.gradle.kts`
```kotlin
android {
    compileSdk = 35
    // SDK 의 platforms/android-35/optional/android.car.jar 를 "컴파일에만" 쓴다.
    // 실행 시에는 차량(Automotive) 기기의 시스템이 가진 구현이 쓰이므로 APK 에 넣지 않는다.
    useLibrary("android.car")

    defaultConfig {
        // 30: Car.createCar(context, handler, timeout, listener) 오버로드와 CAR_WAIT_TIMEOUT_* 가 API 30(Android 11)부터 있다.
        // optional 라이브러리라 lint 가 API 레벨을 검사해 주지 않으므로 직접 맞춰야 한다.
        minSdk = 30
    }
}
```

- 의존성을 추가하지 않습니다. SDK에 이미 `platforms/android-35/optional/android.car.jar`가 있고, `useLibrary`는 그것을 클래스패스에 붙입니다.
- **lint가 이 jar의 API 레벨은 검사하지 않습니다.** 처음에 minSdk를 29로 두었는데, 리스너를 받는 `createCar`가 API 30부터라는 것을 코드 리뷰에서 찾아 30으로 올렸습니다. Android 10 차량에서 연결 버튼을 누르면 `NoSuchMethodError`가 났을 것입니다.
- 같은 jar라도 버전마다 API가 다릅니다. `javap`로 보면 `subscribePropertyEvents`는 android-35 jar에만 있고 android-34 jar에는 없습니다.

✅ **확인**: `./gradlew assembleDebug` 성공, `VehiclePropertyIds` 같은 Car 클래스가 import됩니다.

### 2-2. 매니페스트

📁 `app/src/main/AndroidManifest.xml`
```xml
<!-- 차량(Android Automotive) 기기에만 설치되게 한다 -->
<uses-feature android:name="android.hardware.type.automotive" android:required="true" />

<!-- normal: 설치하면 자동 허용 -->
<uses-permission android:name="android.car.permission.CAR_INFO" />
<uses-permission android:name="android.car.permission.CAR_POWERTRAIN" />
<uses-permission android:name="android.car.permission.CAR_EXTERIOR_ENVIRONMENT" />
<!-- dangerous: 런타임에 사용자에게 요청해야 한다 -->
<uses-permission android:name="android.car.permission.CAR_SPEED" />
<uses-permission android:name="android.car.permission.CAR_ENERGY" />
```

## 3. 구현 단계

### Step 1. 다룰 속성 목록과 값 표시

📁 `app/src/main/java/com/gnoam/carproperty/VehicleProperties.kt`
```kotlin
val ALL: List<VehicleProperty> = listOf(
    VehicleProperty(VehiclePropertyIds.INFO_MAKE, "제조사", Car.PERMISSION_CAR_INFO),
    VehicleProperty(VehiclePropertyIds.PERF_VEHICLE_SPEED, "차속", Car.PERMISSION_SPEED),
    VehicleProperty(VehiclePropertyIds.GEAR_SELECTION, "기어", Car.PERMISSION_POWERTRAIN),
    // ... 주차 브레이크, 시동 상태, 야간 모드, 배터리 잔량
)

/** VHAL 의 차속 단위는 m/s 다. */
fun speedKmh(metersPerSecond: Float): Float = metersPerSecond * 3.6f

fun gearName(gear: Int): String = when (gear) {
    VehicleGear.GEAR_PARK -> "P"
    VehicleGear.GEAR_DRIVE -> "D"
    // ...
    else -> "기타(0x%x)".format(gear) // 기어 값은 비트 플래그(1, 2, 4, 8, 16...)
}
```

- **차속의 단위는 m/s**입니다. 그대로 보여 주면 50km/h가 13.9로 보입니다.
- 이 기기의 `dumpsys car_service`를 보면 기어 속성의 config가 `[4, 1, 2, 8, ...]`입니다. 지원하는 기어 값(N, P, R, D...) 목록입니다.

구독 주기는 변경 방식에 따라 정합니다.

```kotlin
fun subscribeRate(changeMode: Int, wantedHz: Float, minHz: Float, maxHz: Float): Float? = when (changeMode) {
    CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC -> null       // 구독하지 않음
    CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS -> wantedHz.coerceIn(minHz, maxOf(minHz, maxHz))
    else -> 0f                                                           // ON_CHANGE: 주기 의미 없음
}
```

✅ **확인**: `./gradlew testDebugUnitTest` → `VehiclePropertiesTest` 4개 통과(차속 단위, 기어 이름, 구독 주기, 값 없음 처리). `VehiclePropertyIds`·`VehicleGear`는 컴파일 타임 상수라 JVM 테스트에서도 그대로 쓸 수 있습니다.

### Step 2. Car 서비스에 연결

📁 `MainActivity.kt`
```kotlin
car = Car.createCar(this, null, Car.CAR_WAIT_TIMEOUT_DO_NOT_WAIT) { c, ready ->
    if (ready) {
        propertyManager = c.getCarManager(Car.PROPERTY_SERVICE) as CarPropertyManager
    } else {
        propertyManager = null   // car_service 가 죽었다. 살아나면 ready=true 로 다시 불린다
    }
}
// onDestroy: car?.disconnect()
```

- 리스너를 받는 `createCar`를 씁니다. car_service가 재시작되면 이전 매니저는 못 쓰게 되므로, `ready=true`가 다시 오면 매니저를 새로 얻습니다.

✅ **확인**: `Car 서비스 준비됨 (1ms)`.

### Step 3. 속성 정보(config) 보기

```kotlin
log("이 앱이 접근 가능한 속성 ${pm.propertyList.size}개")
val config = pm.getCarPropertyConfig(p.id)   // 미지원이거나 권한이 없으면 null
"${changeModeName(config.changeMode)} type=${config.propertyType.simpleName} areas=${config.areaIds.size} " +
    "rate=${config.minSampleRate}~${config.maxSampleRate}Hz"
```

✅ **확인** (권한 받기 전):
```
이 앱이 접근 가능한 속성 23개
[제조사] STATIC type=String areas=1
[차속] config 없음 (미지원 또는 권한 없음: CAR_SPEED)
[기어] ON_CHANGE type=Integer areas=1
[시동 상태] config 없음 (미지원 또는 권한 없음: CAR_POWERTRAIN)
[배터리 잔량] config 없음 (미지원 또는 권한 없음: CAR_ENERGY)
```

![configs](docs/images/01-configs.png)

- `getCarPropertyConfig`는 **지원하지 않는 속성과 권한이 없는 속성을 구분하지 않고** 둘 다 null입니다.
- 시동 상태는 `CAR_POWERTRAIN`(normal, 이미 허용)인데도 null입니다. `dumpsys car_service`의 속성 목록에 `IGNITION_STATE`가 없으므로 **이 VHAL이 지원하지 않는 것**입니다.

### Step 4. 한 번 읽기

```kotlin
val text = try {
    val areaId = pm.getCarPropertyConfig(p.id)?.areaIds?.firstOrNull() ?: 0
    describe(pm.getProperty<Any>(p.id, areaId))
} catch (e: SecurityException) {
    "권한 없음 (${p.permission.substringAfterLast('.')})"
} catch (e: IllegalArgumentException) {
    "이 차량은 지원하지 않음"
} catch (e: RuntimeException) {
    "읽기 실패: ${e.javaClass.simpleName}"  // API 33+: PropertyNotAvailableException 등
}
```

✅ **확인** (권한 받기 전): 권한이 없는 차속·배터리는 `SecurityException`, 지원하지 않는 시동 상태는 `IllegalArgumentException`이 납니다. 앞의 config 단계에서는 둘이 구분되지 않았지만 `getProperty`의 예외로는 구분됩니다.

```
제조사      Hyundai 42dot
모델       Connect
차속       권한 없음 (CAR_SPEED)
기어       P
시동 상태    이 차량은 지원하지 않음
배터리 잔량   권한 없음 (CAR_ENERGY)
```

![before permission](docs/images/02-read-before-permission.png)

### Step 5. dangerous 권한 요청

```kotlin
val missing = VehicleProperties.RUNTIME_PERMISSIONS.filter {
    ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
}
if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
```

✅ **확인**: 대화상자가 **두 번**(권한 그룹마다 하나) 나옵니다. 첫 번째(차속)는 "위치 정보", 두 번째(배터리)는 "자동차 정보"를 묻습니다. 결과 로그: `권한 결과: CAR_SPEED=true, CAR_ENERGY=true`.

![permission dialog](docs/images/03-permission-dialog.png)

허용한 뒤에는 접근 가능한 속성이 23개에서 **38개**로 늘고, 차속(CONTINUOUS 10~20Hz)과 배터리(CONTINUOUS 1~100Hz)의 config가 보입니다. 읽기도 성공합니다(`0.0 km/h`, `77400 Wh`).

![after permission](docs/images/04-read-after-permission.png)

### Step 6. 구독

```kotlin
val rate = VehicleProperties.subscribeRate(config.changeMode, 1f, config.minSampleRate, config.maxSampleRate)
if (rate == null) { log("STATIC 이라 구독하지 않음"); continue }
@Suppress("DEPRECATION")  // Android 15(API 35)부터는 subscribePropertyEvents 권장. 이 기기는 14
val ok = pm.registerCallback(callback, p.id, rate)

private val callback = object : CarPropertyManager.CarPropertyEventCallback {
    override fun onChangeEvent(value: CarPropertyValue<*>) { /* 화면 갱신 */ }
    override fun onErrorEvent(propertyId: Int, areaId: Int) { /* 로그 */ }
}
// 해제: pm.unregisterCallback(callback)
```

✅ **확인**:
```
[제조사] STATIC 이라 구독하지 않음
[차속] registerCallback rate=10.0Hz → true     ← 1Hz 를 원했지만 최소 10Hz 로 맞춰짐
[기어] registerCallback rate=0.0Hz → true
[배터리 잔량] registerCallback rate=1.0Hz → true
event ← 기어 = P                               ← 등록 직후 현재 값이 한 번 온다
event ← 차속 = 0.0 km/h                         ← 값이 같아도 주기마다 계속 온다
```

![subscribed](docs/images/05-subscribed.png)

- **CONTINUOUS는 값이 바뀌지 않아도 주기마다** 이벤트가 옵니다. 0km/h로 서 있어도 차속 이벤트가 쌓입니다.
- **ON_CHANGE는 등록하자마자 현재 값을 한 번** 보내고, 이후로는 바뀔 때만 옵니다. 그래서 구독 전에 따로 읽지 않아도 화면을 채울 수 있습니다.

### Step 7. 에뮬레이터에서 값 바꾸기 (Pleos Virtual Console)

이 이미지는 user 빌드라 `adb shell cmd car_service get-property-value` 같은 디버그 명령이 막혀 있습니다(`requires non-user build`, 직접 확인). 값을 넣는 `inject-vhal-event`도 같은 이유로 쓸 수 없을 것으로 봅니다(⚠ 시도하지 않음). 대신 이미지 안의 VHAL 쪽 프로세스(uid 1054)가 **8088 포트에 웹 콘솔**을 열고 있습니다.

```bash
adb forward tcp:18088 tcp:8088
# 브라우저로 http://127.0.0.1:18088/ 열기 → "Pleos Connect Virtual Console"
```

![console](docs/images/08-virtual-console.png)

- 콘솔 페이지가 **브라우저에 열려 있어야** 값을 바꿀 수 있습니다. 페이지가 1초마다 `/browser/session`으로 신호를 보내고, 페이지 없이 API만 부르면 `503 {"error":"emulator_inactive"}`가 돌아옵니다.
- 페이지가 열려 있는 동안에는 페이지가 쓰는 API를 직접 불러도 됩니다(페이지 소스에서 확인).

```bash
curl -X PUT "http://127.0.0.1:18088/vehicle/gear?gear=Drive"          # Park / Reverse / Neutral / Drive
curl -X PUT "http://127.0.0.1:18088/vehicle/controls?speed=50&accelerator=0&brake=0"
curl http://127.0.0.1:18088/vehicle/state
```

✅ **확인**: 기어를 Drive로 바꾸면 바로 `event ← 기어 = D`, 속도를 30으로 두면 `30.0 → 29.0 → ... → 20.0 km/h`처럼 감속하는 이벤트가 0.5초쯤마다 1km/h씩 옵니다.

### Step 8. 주행 중에는 화면이 막힌다

기어를 D(또는 N)로 바꾸면 **속도가 0이어도** 앱 화면이 흐려지고 "주행 중에는 사용할 수 없습니다"가 덮입니다. P로 돌아가야 풀립니다.

![blocked](docs/images/06-blocked-while-driving.png)

✅ **확인한 것** (logcat):
```
DrivingStateRepository: Driving state is changed to: true
UxRestriction changed: isRequiresDistractionOptimization=true, activeRestrictions=80
...
DrivingStateRepository: Driving state is changed to: false     ← P 로 돌아옴
```

- 막혀 있는 동안에도 Activity는 resumed 상태로 남아 있었고(`dumpsys activity top`의 `mResumed=true`), **구독 콜백도 계속 왔습니다**(30→20km/h 이벤트가 이 동안 기록됨). 이 이미지에서는 화면 위에 덮개를 씌우는 방식이었습니다.
- AOSP 기본 구현은 대신 차단용 Activity(`ActivityBlockingActivity`)를 띄운다고 알려져 있습니다. 이 이미지는 Pleos 홈 화면이 처리하는 것으로 보입니다(⚠ 추정).

### Step 9. distractionOptimized 선언

📁 `AndroidManifest.xml`
```xml
<activity android:name=".MainActivity" android:exported="true">
    <!-- 주행 중에도 이 화면을 보여도 된다고 "선언"한다(운전자 주의 분산 최적화). 실제 허용 여부는 시스템이 판단 -->
    <meta-data android:name="distractionOptimized" android:value="true" />
    ...
</activity>
```

✅ **확인**: 다시 설치하고 D, 50km/h로 두어도 화면이 막히지 않고 차속과 기어가 실시간으로 바뀝니다(맨 위 오른쪽 스크린샷).

- 이 선언은 "이 화면은 운전 중에 봐도 안전하게 만들었다"는 **약속**일 뿐입니다. 플랫폼은 실제로 그렇게 만들었는지 검사하지 못하고, Google Play 심사에서 가이드라인 준수를 확인합니다([AOSP Driver Distraction Guidelines](https://source.android.com/docs/automotive/driver_distraction/guidelines)).
- 이번에는 `adb install`로 깐 앱(스토어 설치 아님)인데도 선언이 그대로 통했습니다. 다른 이미지나 실차에서도 그런지는 확인하지 못했습니다.

## 4. 실행 결과

환경: Pleos_Connect_v2_1_0 AVD (Android 14 automotive, user 빌드), `-read-only`. 단위 테스트: `VehiclePropertiesTest` 4개 통과.

| 확인 항목 | 결과 |
|---|---|
| Car 연결 | `Car 서비스 준비됨 (1ms)` |
| 권한 전 접근 가능 속성 / 후 | 23개 / 38개 |
| 권한 없는 속성 읽기 | `SecurityException` |
| 지원하지 않는 속성(IGNITION_STATE) 읽기 | `IllegalArgumentException`. config도 null |
| dangerous 권한 대화상자 | 그룹마다 1번, 차속은 "위치 정보"로 표시 |
| 차속 구독 1Hz 요청 | 최소값 10Hz로 맞춰 등록 |
| ON_CHANGE 구독 직후 | 현재 값 이벤트 1번 |
| 콘솔로 기어 D, 속도 30·50 | 이벤트 수신, 감속도 이벤트로 보임 |
| D 또는 N (속도 0 포함) | 화면 차단, P로 돌아오면 해제 |
| 차단 중 구독 콜백 | 계속 수신 |
| `distractionOptimized=true` | D, 50km/h에서도 화면 정상 |
| `cmd car_service get-property-value` | `requires non-user build`로 거부 |

**확인하지 못한 것**
- 속성 **쓰기**(`setProperty`). 공조 같은 쓰기 속성은 `CONTROL_*` 권한이 필요하고 대부분 signature 등급입니다.
- 영역이 여러 개인 속성(좌석 온도 등)과 `onErrorEvent`가 실제로 오는 상황.
- `subscribePropertyEvents`(Android 15 API). 이 기기는 Android 14입니다.
- car_service가 재시작될 때 `ready=false → true`가 오는지. user 빌드라 서비스를 죽일 수 없었습니다.
- 다른 차량 이미지·실차에서 `distractionOptimized`가 사이드로드 앱에도 통하는지.
- Android 11~12 차량. 코드 리뷰에서 "옛 버전은 `CarPropertyManager`가 만들어질 때 config 목록을 복사해 두므로, 권한을 런타임에 허용해도 Car에 다시 연결해야 반영될 수 있다", "`getProperty`가 예외 대신 null을 돌려줄 수 있다"는 지적이 있었습니다(⚠ 미검증, 이번 기기는 Android 14라 허용 즉시 23→38개로 늘었음).

## 5. 이슈 사항 / 함정

### 5-1. 이번에 직접 겪은 것
- **"config 없음"의 이유가 둘**: 미지원과 권한 없음이 똑같이 null입니다. `getProperty`의 예외(`IllegalArgumentException` / `SecurityException`)나 `dumpsys car_service` 속성 목록으로 구분합니다.
- **차속 권한이 위치 그룹**: 사용자는 "위치 정보" 요청으로 봅니다. 거절 이유를 설명할 화면을 준비하는 게 좋습니다.
- **CONTINUOUS 구독은 로그가 넘친다**: 10Hz면 1초에 10줄입니다. 화면 갱신이나 로그는 값이 바뀔 때만 하도록 거르는 것이 보통입니다(이 예제는 동작을 보이려고 거르지 않음).
- **user 빌드에서는 값 주입 명령이 막힌다**: 이 이미지에서는 Virtual Console을 썼습니다. 콘솔 페이지가 열려 있어야 합니다.
- **콘솔 탭이 뒤에 숨어 있으면 쓰기가 가끔 503**: 브라우저가 숨은 탭의 타이머를 늦추면 1초 신호가 끊겨 `emulator_inactive`가 됩니다. 이때 기어를 D로 둔 채 P로 못 돌리는 일이 있었고, 페이지를 새로 고친 뒤 P로 돌렸습니다. 값을 바꾸기 전후로 `/vehicle/state`를 확인합니다.
- **주행 중 차단은 D뿐 아니라 N, 속도 0에서도**: 이 이미지는 P가 아니면 주행 상태로 봤습니다.
- **(테스트 도구) uiautomator 텍스트가 오래된 값을 돌려줌**: 이벤트가 1초에 10번씩 화면을 바꾸는 동안 `uiautomator dump`의 텍스트는 몇 분 전 값이었습니다. 결과는 스크린샷과 logcat으로 확인했습니다.

### 5-2. 알려진 함정 (문서 기준, 이번에 재현은 안 함)

| 증상 | 원인 | 대처 |
|---|---|---|
| 폰에서 실행하면 `NoClassDefFoundError: android.car.Car` | Car API는 Automotive 기기에만 있음 | `uses-feature automotive required=true`(스토어 설치를 막음, `adb install`은 못 막음). 코드에서 `FEATURE_AUTOMOTIVE`를 확인하려면 그 전에 Car 타입을 건드리지 않아야 함(이 예제는 콜백을 `lazy`로 만듦, 폰에서는 미검증) |
| `getProperty`가 값 대신 예외 | API 33+에서는 값을 지금 읽을 수 없으면 `PropertyNotAvailableException` 등을 던짐 | 예외를 잡고 "사용 불가"로 표시 |
| `registerCallback` deprecated 경고 | Android 15에서 `subscribePropertyEvents`로 대체 | 이 예제는 Android 14 기기라 `registerCallback` 유지 |

### 5-3. 이 예제가 단순화한 부분
- 화면 회전 등으로 Activity가 다시 만들어지면 연결과 구독을 처음부터 다시 합니다. 실제 앱이라면 ViewModel이나 Service에 두는 편이 낫습니다.
- 구독 해제를 `onDestroy`에서만 합니다. 화면이 안 보일 때도 이벤트를 받습니다.
- `CarPropertyValue.getStatus()`는 Android 14에서 deprecated입니다(대체: `getPropertyStatus()`). 이 예제는 옛 API로 통일했습니다.

## 6. 면접 포인트
- **Q. 앱이 차속을 읽는 경로는?** `Car.createCar` → `CarPropertyManager` → Binder → `car_service`(권한 확인, 주기 조정) → VHAL(AIDL HAL) → 차량 네트워크. 앱은 VHAL에 직접 접근하지 않습니다.
- **Q. ON_CHANGE와 CONTINUOUS의 차이는?** ON_CHANGE는 값이 바뀔 때만(등록 직후 현재 값 1번), CONTINUOUS는 주기마다 옵니다. CONTINUOUS의 주기는 속성의 min~max로 맞춰집니다(이 기기 차속은 1Hz 요청이 10Hz가 됨).
- **Q. 차량 권한 중 런타임 요청이 필요한 것은?** dangerous 등급인 `CAR_SPEED`, `CAR_ENERGY` 등입니다. 차속은 위치 권한 그룹에 속합니다. 쓰기용 `CONTROL_*`는 대부분 시스템 앱 전용입니다.
- **Q. 주행 중에 앱 화면이 막히는 이유와 푸는 법은?** CarUxRestrictions가 "주의 분산 최적화 필요" 상태가 되면 최적화로 선언되지 않은 Activity는 막힙니다. Activity에 `distractionOptimized` meta-data를 선언하고, 실제로 가이드라인(글자 수, 터치 횟수 제한 등)을 지켜야 합니다. 스토어 심사에서 확인합니다.
- **Q. 지원하지 않는 속성과 권한 없는 속성을 어떻게 구분하나?** config는 둘 다 null입니다. `getProperty` 예외 종류로 구분합니다.

## 7. 참고
- [CarPropertyManager (developer.android.com)](https://developer.android.com/reference/android/car/hardware/property/CarPropertyManager)
- [CarPropertyEventCallback](https://developer.android.com/reference/android/car/hardware/property/CarPropertyManager.CarPropertyEventCallback)
- [Vehicle Properties (AOSP)](https://source.android.com/docs/automotive/vhal/properties)
- [Driver Distraction Guidelines (AOSP)](https://source.android.com/docs/automotive/driver_distraction/guidelines)
- 이 저장소: [19-BLE](../19-BLE/README.md)(같은 에뮬레이터), [AOSP 포팅 조사](../docs/research/aosp-porting.md)(VHAL, AIDL HAL)
