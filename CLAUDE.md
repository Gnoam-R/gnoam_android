# gnoam_android — 프로젝트 규칙과 진행 기록

독립 프로젝트입니다. 다른 학습 위키나 저장소와 연동하지 않습니다. 계획은 `docs/PRD.md`에 있습니다.

## 규칙
- 주제 하나 = 폴더 하나(`NN-Topic/`) = 독립 Gradle 프로젝트입니다. 루트에는 Gradle 프로젝트를 두지 않습니다.
- 모든 프로젝트의 `gradle/libs.versions.toml`은 **같은 내용**이어야 합니다. 확인: `md5 -q [0-9][0-9]-*/gradle/libs.versions.toml 06-*/AIDL/gradle/libs.versions.toml | sort -u`의 결과가 한 줄이어야 합니다.
- 의존성 버전은 build 스크립트에 하드코딩하지 않습니다. 어노테이션 프로세서가 필요하면 KSP를 씁니다(kapt 금지).
- README는 PRD §5 템플릿(7개 절)을 따릅니다. 실행 결과에는 **직접 재현한 것만** 적고, 확인하지 못한 것은 "확인하지 못한 것"으로 따로 표시합니다.
- 브랜치는 `phase-N/<주제>`, 커밋은 Conventional Commits(`feat(NN-topic): ...`) 형식을 씁니다.
- 빌드: `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`, `local.properties`에 `sdk.dir=/Users/gnoam/Library/Android/sdk`(git에 올리지 않음).
- 실행 검증용 기기: 로컬 AVD `Pleos_Connect_v2_1_0`(API 34 automotive, production 이미지라 `adb root` 불가). `emulator -avd Pleos_Connect_v2_1_0 -no-window -read-only -no-snapshot`으로 띄우면 AVD를 변경하지 않습니다.

## 진행 기록

### Phase 0 — 저장소 정리 (2026-12-13, 브랜치 `phase-0/cleanup`)
- Android용 `.gitignore`를 추가하고, 추적 중이던 `.gradle/`, `.idea/`, `local.properties`를 추적에서 뺐습니다.
- `Handler`에 커밋돼 있던 merge 충돌 표시를 제거했습니다(Updated upstream 쪽을 유지). `HandlerThread.start()` 누락도 보완했습니다.
- 폴더를 재정렬했습니다: 01-Handler-Looper, 02-Coroutine-Basics(원래 `DataBinding/`, 내용은 Coroutine), 03-LiveData(원래 루트 `app/`, 독립 프로젝트로 만듦), 04-ViewModel-Factory, 05-Kotlin-Flow.
- 툴체인을 통일했습니다: Gradle 8.11.1, AGP 8.9.2, Kotlin 2.1.20, SDK 35, JVM 17. `android.arch.lifecycle:extensions`와 okhttp alpha 의존성은 제거했습니다.
- 05-Kotlin-Flow에서 존재하지 않는 `ApiUserAdapter`를 참조하던 줄은 `TODO(Phase 2)`로 주석 처리했습니다.
- 검증: 01~05 모두 `assembleDebug`가 성공했습니다.

### Phase 1 — AIDL (2026-12-13, 브랜치 `phase-1/aidl`, `phase-0/cleanup` 위에 쌓음)
- `git subtree add`로 `AIDL_service_braodcast`를 커밋 기록과 함께 `06-AIDL-Service-Broadcast/`에 가져왔습니다. 원본 저장소는 그대로 두었습니다.
- api / server / client로 나누어 실제 IPC를 구성했습니다. oneway 콜백, Parcelable, DeathRecipient, signature 권한, `<queries>`를 다룹니다.
- 템플릿 사용 대상이 아닌 원본 app의 ExampleUnitTest와 ExampleInstrumentedTest(패키지가 맞지 않음)는 삭제했습니다.
- 검증: 빌드가 성공했습니다. 에뮬레이터에서 bind, sync/async add, 중복 unbind, force-stop(binderDied), 재연결을 확인했습니다. 결과는 README §4에 있습니다.
- **확인하지 못한 것**: 서버가 crash나 kill로 죽은 뒤 `BIND_AUTO_CREATE`로 자동 재연결되는지. root가 가능한 이미지가 필요합니다.

### Phase 2 — 기존 예제 완성 (2026-12-13, 브랜치 `phase-2/existing-examples`, `phase-1/aidl` 위에 쌓음)
- 공유 카탈로그에 KSP(2.1.20-1.0.32), room-compiler, coroutines-test, arch core-testing을 추가했습니다.
- 01: 버튼별 예제(post / HandlerThread / 잘못된 스레드 / Message)로 정리했습니다. `tv_main`을 wrap_content로 바꿔 CalledFromWrongThreadException이 실제로 나게 했습니다(match_parent면 requestLayout이 안 불려 예외가 안 남).
- 02: onCreate의 runBlocking을 없앴습니다. 로직은 `CoroutineSamples`로 분리하고 runTest 가상 시간 테스트 3개를 추가했습니다.
- 03: `MessageStore`(backing property, map)를 만들고, setValue와 postValue 비교, onStop 중 변경 예제와 테스트 2개를 추가했습니다.
- 04: Manifest 누락(Activity, INTERNET), setupUI/observer/adapter 버그, room-compiler, flowOn(IO), DB 싱글톤을 고쳤습니다. ViewModel 테스트 3개를 추가했습니다. JVM 테스트의 `Log` 때문에 `unitTests.isReturnDefaultValues = true`를 켰습니다.
- 05: 한 화면에 single / zip / series / Room 캐시 / error 예제를 모았습니다. StateFlow + repeatOnLifecycle, viewModelFactory DSL, ListAdapter를 쓰고 ViewModel 테스트 5개를 추가했습니다. 미완성이던 `singlenetwork/`는 지웠습니다.
- 검증: 새로 클론한 상태에서 6개 프로젝트 모두 assembleDebug와 testDebugUnitTest가 성공했습니다. 01~05는 에뮬레이터에서 직접 실행했고, 결과는 각 README §4에 있습니다.
- 에뮬레이터 함정: 이 Automotive 이미지는 HOME을 눌러도 앱이 multi-window로 보여 onStop이 안 불립니다. 다른 Activity로 가려야 STOPPED가 됩니다. 구성 변경 재현은 `adb shell cmd uimode night yes`로 합니다.
- **확인하지 못한 것**: 05의 repeatOnLifecycle 수집 중단(기기), Loading 상태 화면 캡처(테스트로만 확인).

### Phase 2 보강 — README 단계별 가이드화 (2026-12-13, 같은 브랜치)
- 01~05 README를 AIDL README처럼 "§0 작업 순서 표 + 파일 트리 → Step마다 📁 파일 경로·코드·✅ 확인 → 생성 파일(ViewBinding, Room `_Impl`) → 스크린샷" 형식으로 다시 썼습니다. 06에는 실행 스크린샷을 추가했습니다.
- 스크린샷은 `NN/docs/images/`에 있습니다. 찍는 법: voicecompanion 오버레이를 `am force-stop --user 10 com.example.voicecompanion`으로 끄고, `wm density 320`(크기는 그대로. `wm size`를 바꾸면 차량 UI가 화면을 차지함)으로 키운 뒤, 앱 노드 영역만 잘라 900px로 줄입니다. 끝나면 `wm density reset`.
- 01에서 새로 확인: 백그라운드 `setText`로 예외가 난 뒤에는 catch해도 레이아웃 요청이 멈춰 화면 갱신이 망가집니다(README Step 5).
- 확인하지 못한 것: 04/05의 Loading 화면(응답이 빨라 캡처 못 함), 02 취소 화면(로그가 넘쳐 잘림, 텍스트 결과만 기록).

- PR #1(phase-1/aidl), PR #2(phase-2/existing-examples)는 2026-12-13 main에 머지했습니다(merge commit, subtree 기록 보존).

### Phase 3 — BLE + 리서치 (2026-12-13, 브랜치 `phase-3/ble`, main 위)
- 19-BLE: common(UUID·인코딩) / peripheral(GATT 서버·광고) / central(스캔·GATT 클라이언트·`GattQueue`) 3모듈. 단위 테스트 8개(BleProtocolTest 5, GattQueueTest 3). 별도 리뷰 패스에서 `encodeMessage`가 이모지(서로게이트 쌍)를 2바이트로 세어 512바이트 한도를 넘기는 버그를 찾아 코드 포인트 단위로 고쳤습니다. 나머지 지적은 README 5-3에 "단순화한 부분"으로 적었습니다.
- 번호 19는 주제 ID입니다(07·08보다 먼저 진행). 카탈로그 확인 명령을 `[0-9][0-9]-*/`로 바꿨습니다(`0*/`는 19를 빠뜨림).
- 검증: Pleos AVD를 `-read-only`로 두 번 띄우면(포트 5554/5556) netsimd 하나에 붙어 서로 BLE로 보입니다. 광고·스캔·연결·MTU 517·CCCD·notify·read/write·큐 없이 read 2번(두 번째 false)을 확인했습니다. adb는 `-s emulator-555x`로 기기를 고릅니다.
- 함정: 이 이미지에는 시스템 GATT 서버 `ai.pleos.playground.service.cap`이 등록돼 있어 Central이 close해도 LE 링크가 남고 Peripheral에 끊김 콜백이 오지 않습니다. 초기화는 `adb shell cmd bluetooth_manager disable` → `enable`.
- 리서치: `docs/research/aosp-porting.md`(이 Mac에서는 AOSP 빌드 불가: arm64, RAM 16GB, 여유 42GB), `docs/research/roadmap-gaps.md`(20~27 후보). PRD §6 로드맵에 반영했습니다.
- **확인하지 못한 것**: API 32 이하 BLE 경로, Read Blob(offset>0), 133 오류, 실제 휴대폰, `cancelConnection`.

- PR #3(phase-3/ble)은 2026-12-13 main에 머지했습니다.

### Phase 4 — 25 차량 속성 (2026-12-13, 브랜치 `phase-4/car-property`, main 위)
- 25-Car-Property: `useLibrary("android.car")`(SDK `optional/android.car.jar`, 의존성 추가 없음), minSdk 30(이 프로젝트만. 리스너를 받는 createCar 가 API 30부터, 리뷰에서 발견). Car 연결 → config → getProperty → 런타임 권한 → registerCallback. 단위 테스트 4개(VehiclePropertiesTest).
- 이 이미지(user 빌드)는 `cmd car_service get-property-value` 등이 `requires non-user build`로 막힘. 값 바꾸기는 **Pleos Virtual Console**: `adb forward tcp:18088 tcp:8088` 후 브라우저로 `http://127.0.0.1:18088/`를 열어 둔 상태에서 `PUT /vehicle/gear?gear=Drive`, `PUT /vehicle/controls?speed=50&accelerator=0&brake=0`. 페이지가 안 열려 있거나 탭이 숨어 신호가 늦으면 503 `emulator_inactive`(새로 고침 후 재시도, 끝나면 P·0km/h로 되돌리기).
- 확인: `CAR_SPEED`(위치 그룹)·`CAR_ENERGY`는 dangerous, 나머지는 normal. 차속 1Hz 요청 → 10Hz로 맞춰짐. ON_CHANGE는 등록 직후 현재 값 1번. IGNITION_STATE는 이 VHAL 미지원. D/N(속도 0 포함)이면 화면 차단, `distractionOptimized` meta-data를 넣으면 사이드로드 앱도 차단 안 됨. 차단 중에도 콜백은 계속 옴.
- 함정: 10Hz로 화면이 바뀌는 동안 `uiautomator dump` 텍스트가 오래된 값 → 스크린샷·logcat으로 확인.
- **확인하지 못한 것**: setProperty(쓰기), 다중 영역 속성, onErrorEvent, subscribePropertyEvents(API 35), car_service 재시작 시 재연결.

- PR #4(phase-4/car-property)는 2026-12-13 main에 머지했습니다.

### Phase 5 — 07 MVVM (2027-01-01, 브랜치 `phase-5/mvvm`, main 위)
- 07-MVVM: 같은 사용자 목록 화면을 커밋으로 나눠 리팩터링. `a8d42bb` Activity에 모두 → `a2a2ed4` Repository → `7a2dfd6` ViewModel + sealed `UserUiState`(LiveData) → `97ca8d8` 테스트. README가 이 해시를 가리키므로 **squash·rebase하지 말고 merge commit으로** 머지합니다.
- 네트워크 대신 `FakeUserApi`(1.5초 지연, 실패 가능)를 써서 로딩·실패를 재현합니다. 단위 테스트 7개(Repository 2, ViewModel 5).
- 검증: 세 단계 APK에 같은 시나리오 실행. 요청 횟수 7 / 7 / 3, ★와 에러 화면은 3단계에서만 재생성 뒤 유지. Repository만 분리한 2단계는 1단계와 결과가 같음.
- 별도 리뷰에서 1단계의 겹친 요청 버그(목록과 에러가 함께 보임)를 찾아 재현했고, README에 MVVM으로 바꾸는 이유로 넣었습니다.
- **확인하지 못한 것**: 프로세스 종료 뒤 복원, API 35 edge-to-edge, 실제 회전(다크 모드 전환으로 대신함).

- PR #5(phase-5/mvvm)는 2027-01-01 main에 머지했습니다.

### Phase 6 — 08 Flow (2027-01-01, 브랜치 `phase-6/flow`, main 위)
- 08-Flow: 07을 복사해 커밋으로 나눠 전환. `3950cbe` 출발점 → `d9226e1` StateFlow + repeatOnLifecycle → `9094061` 검색(debounce·combine·flatMapLatest·stateIn) → `da56ab1` retry·SharedFlow. README가 이 해시를 가리키므로 **merge commit으로** 머지합니다. 단위 테스트 13개(Repository 4, ViewModel 9).
- 별도 리뷰에서 "실패하는 요청" 뒤의 검색이 모두 실패하는 버그(StateFlow에 마지막 `Request`가 남음)를 찾아 테스트로 재현하고 고쳤습니다.
- 검증 방법: 다른 Activity(`am start -a android.settings.SETTINGS`)로 가리면 앱이 STOPPED가 됩니다. 이 상태에서 `am kill --user 10 <pkg>`로 프로세스 종료 복원을 재현합니다(07에서 못 했던 것). 2초 가림은 재요청 없음, 7초는 재요청.
- 함정: `wm density 320`에서는 앱 창이 하단 차량 바보다 62px 아래까지 내려가 Snackbar 같은 하단 UI가 가려집니다. 하단 UI는 원래 밀도(160)에서 확인합니다. Toast는 이 이미지 화면에 보이지 않았습니다.
- **확인하지 못한 것**: 실제 네트워크, API 35 edge-to-edge.

- PR #6(phase-6/flow)은 2027-01-01 main에 머지했습니다.

### Phase 7 — 09 Flow 테스트 (2027-01-01, 브랜치 `phase-7/flow-test`, main 위)
- 공유 카탈로그에 Turbine 1.2.0을 추가했습니다(1.2.1은 coroutines 1.10.2를 끌어와 공통 버전 1.9.0과 어긋남).
- 09-Flow-Test: 앱 코드는 08과 같고 테스트만 바꿈. `f2bc2d9` 출발점 → `dc02de4` Turbine → `ab32578` 보강. README가 이 해시를 가리키므로 **merge commit으로** 머지합니다. 단위 테스트 22개(Basics 7, Repository 4, ViewModel 11).
- 검증: 앱에 버그 18개를 하나씩 넣고 두 방식을 비교했습니다. 08 방식 12개, Turbine 처음 17개, 보강 뒤 18개를 잡음. 실험 스크립트는 저장소에 넣지 않았습니다.
- 함정: `awaitItem()`은 가상 시간을 자동으로 넘겨 늦게 시작하는 버그를 숨깁니다. 시간이 중요하면 `currentTime`으로 확인합니다.
- **확인하지 못한 것**: 계측 테스트(`androidTest`), Turbine 1.2.1 + coroutines 1.10 조합.

### 다음
- 10 Hilt, 11 Room + Flow, 21 Binder 심화, 20 BLE 보안. PRD §6 참고.
