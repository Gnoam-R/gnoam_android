# PRD — gnoam_android 안드로이드 예제 저장소

- 작성일: 2026-12-13
- 이 저장소는 독립 프로젝트다(다른 학습 위키·저장소와 연동하지 않는다).
- 대상 저장소: `Gnoam-R/gnoam_android` (main, 마지막 커밋 2025-02-15)
- 기준 예제: `Gnoam-R/AIDL_service_braodcast` (main)

---

## 1. 배경과 목적

`gnoam_android`에는 Coroutine, Handler, LiveData, ViewModelFactory, Kotlin Flow 예제가 폴더별로 있다. 하지만 일부는 빌드가 안 되고 일부는 중간에 멈춰 있다. 설명 문서도 거의 없다.
`AIDL_service_braodcast`는 **"코드 + 설정 방법 + 단계별 설명 + 이슈 사항"이 담긴 README** 형식이고, 앞으로 쓸 예제의 기준 형식이 된다.

**목적**: 안드로이드 핵심 주제(AIDL, Service/Broadcast, Handler, Coroutine, Flow, MVVM 등)를 **주제마다 독립 예제 하나 + 설명 README 하나**로 차근차근 쌓는다. 각 예제는
1. 클론한 뒤 바로 빌드하고 실행할 수 있고,
2. README만 읽어도 개념, 설정, 구현 순서, 함정을 이해할 수 있고,
3. "왜 이렇게 했는가"(설계 이유·대안·트레이드오프)를 README에서 설명한다.

## 2. 현황 분석 (두 저장소를 모두 열어 확인한 결과)

### 2.1 gnoam_android 폴더 구성

| 폴더 | 실제 내용 | 상태 | 문제 |
|---|---|---|---|
| `DataBinding/` | **Coroutine 기초** (`runBlocking`, `coroutineScope`, `launch`) | 동작함 | 폴더 이름이 내용과 다름(namespace `com.gnoam.coroutine`, rootProject `coroutine`). DataBinding 코드는 없음. 루트 README(`# gnoam_android`)가 이 폴더 안에 잘못 들어가 있음. `runBlocking`을 메인 스레드에서 호출함(설명용이라면 주석이 필요함) |
| `Handler/` | Handler / Looper / Message | **빌드 실패** | `MainActivity.kt`에 `<<<<<<< Updated upstream` 같은 **git 충돌 표시가 커밋됨**. `HandlerThread.start()`를 호출하지 않아 looper가 null이 됨(test2) |
| `app/` (루트) | MutableLiveData + ViewBinding | **단독으로 열 수 없음** | 루트에 `settings.gradle.kts`와 `build.gradle.kts`가 없어 고아 모듈이 됨. 루트에는 `gradle/libs.versions.toml`과 wrapper만 있음 |
| `KotlinFlow/` | Flow + Retrofit + Room 예제 시작 단계 | **미완성, 빌드 실패 예상** | Activity와 ViewModel이 비어 있음. `ApiUserAdapter`를 참조하는데 클래스가 없음. ApiHelper 구현체가 없음. room-compiler가 주석 처리되어 있음 |
| `viewModelFactory/` | ViewModelFactory + Flow → LiveData + Retrofit + Room | **미완성** | `setupUI()`를 호출하지 않음. observer가 비어 있음. 어댑터가 email을 name ID(`textViewUserName`)에 바인딩함. `MainActivity`에서 `SingleNetworkActivity()`를 직접 생성함. room-compiler(kapt/ksp)가 없어 Room을 쓰면 런타임 크래시가 남. `android.arch.lifecycle:extensions`(폐기된 라이브러리)를 씀 |

공통 문제:
- `.gitignore`가 macOS 템플릿뿐이라 **`.gradle/`, `.idea/`, `local.properties`가 커밋되어 있음**(`local.properties`에는 로컬 SDK 경로가 들어 있음).
- 프로젝트마다 AGP(8.1.2와 8.7.2), Kotlin(1.9.0과 1.9.24), Gradle(8.0과 8.10.2), compileSdk(34와 35), jvmTarget(1.8과 11)이 다름. 버전 카탈로그를 쓰는 곳과 하드코딩한 곳이 섞여 있음.
- 주제 README가 없음.
- 커밋 메시지 형식이 섞여 있음(`feat:`, `[feat] [...]`, `- ...`).
- mock API(`https://5e510330f2c0d300147c034c.mockapi.io/users`)는 2026-12-13 기준 HTTP 200으로 살아 있음. 외부 서비스라 언제든 사라질 수 있음.

### 2.2 AIDL_service_braodcast (기준 예제)

구성: 루트 `README.md`와 단독 Gradle 프로젝트 `AIDL/`.

- **README 구성**: `Setting`(gradle `buildFeatures { aidl = true }`) → `.aidl` 파일과 패키지 경로 만들기 → 빌드하면 Stub 생성(스크린샷) → Service에서 Stub 구현 → `이슈 사항`(clean 후 생성된 Java 파일이 사라져 오류가 나는 현상과 다시 빌드해서 해결한 과정).
  이 **"설정 → 단계 → 결과 → 이슈"** 흐름이 좋아서 템플릿으로 삼는다.
- **코드**: `IMyAidlInterface.aidl`(`int add(int,int)`), Stub을 구현한 `IMyAidlService`, `MyBroadCastReceiver`. 커스텀 액션 두 개(`BOOT_COMPLETED`, `BOOT_ENDED`)로 bind/unbind를 하고, `getRunningServices`로 서비스가 실행 중인지 확인한다.

보강하면 좋은 점(가져온 뒤 Phase 1에서 다룬다):
| 항목 | 현재 | 보강 |
|---|---|---|
| IPC 여부 | 같은 앱, 같은 프로세스라 실제로는 프로세스 간 통신이 아님 | `android:process=":remote"`로 분리하거나 서버/클라이언트 앱 2개(모듈 2개)로 나눠 진짜 IPC를 보여줌 |
| 결과 표시 | `add()`를 한 번도 호출하지 않음. `tv_result`에 반영하는 코드가 주석 처리됨 | 연결 후 `add()`를 호출해 화면에 표시 |
| unbind | `unbindService` 뒤에 `aidlService = null`을 하지 않아 두 번째 unbind에서 `IllegalArgumentException`이 날 수 있음 | 상태를 정리하고 중복 unbind를 막음 |
| 수명주기 | Receiver를 등록만 하고 해제하지 않음. Receiver가 Activity Context를 붙잡고 있음 | `onDestroy`에서 해제. bind 주체는 Activity로 옮김 |
| 브로드캐스트 | 암시적 Intent | `setPackage(packageName)`으로 명시(Android 14+ 권장 방식). 액션 이름이 시스템 `BOOT_COMPLETED`와 헷갈리지 않게 바꿈 |
| 서비스 확인 | `getRunningServices`(API 26부터 폐기, 자기 앱 서비스만 보임) | `onServiceConnected` 상태로 판단. README에 폐기 사실을 적음 |
| 심화 | — | `oneway` 콜백 인터페이스, Parcelable 전달, `linkToDeath`(DeathRecipient), Binder 스레드 풀 설명 |

## 3. 목표와 비목표

**목표**
- G1. 기존 예제를 모두 **빌드되는 상태**로 정리한다(Phase 0).
- G2. AIDL 예제를 히스토리를 보존한 채 이 저장소로 가져오고 보강한다.
- G3. 주제마다 README 템플릿(§5)을 적용한 예제를 하나씩 추가한다.
- G4. 루트 README에 전체 목차와 학습 순서를 둔다.

**비목표**
- 하나의 앱에 모든 기능을 넣는 "쇼케이스 앱"은 만들지 않는다(주제마다 독립 예제).
- 배포용 품질(디자인, 다국어, 릴리스 빌드)은 목표가 아니다.
- 폐기된 기술(AsyncTask, Loader 등)은 다루지 않는다. 필요하면 README의 비교 문단에서만 언급한다.

## 4. 저장소 구조 (결정 필요 → 권장안)

### 4.1 선택지

| 안 | 내용 | 장점 | 단점 |
|---|---|---|---|
| **A. 주제별 독립 Gradle 프로젝트** (현재 방식) | `NN-Topic/`마다 settings, wrapper, app이 따로 있음 | 주제 하나만 열면 됨. 주제끼리 영향이 없음. AIDL 저장소 구조를 그대로 가져올 수 있음 | 버전을 맞추려면 폴더마다 손대야 함. wrapper가 중복됨 |
| B. 단일 루트 + 주제별 모듈 | 루트 `settings.gradle.kts`에서 `:aidl`, `:flow` … 를 include | 버전 카탈로그 하나로 관리. 한 번에 전체 빌드와 CI 가능 | 모듈 하나가 깨지면 전체 sync가 실패함. AIDL 서버/클라이언트 같은 다중 앱 구성이 복잡해짐 |

**권장: A안 유지 + 규칙으로 일관성 확보.** 학습용 저장소에서는 "그 주제만 열어서 바로 실행"하는 것이 가장 중요하다. 버전이 흩어지는 문제는 §4.3의 기준 버전표와 Phase 0 일괄 정리로 막는다.

### 4.2 목표 디렉터리

```
gnoam_android/
├── README.md                  # 전체 목차, 학습 순서, 공통 환경
├── .gitignore                 # Android 표준(.gradle, .idea, local.properties, build/)
├── docs/
│   ├── PRD.md                 # 이 문서
│   └── TEMPLATE_README.md     # 주제 README 템플릿(§5)
├── 01-Handler-Looper/
├── 02-Coroutine-Basics/       # ← 현재 DataBinding/
├── 03-LiveData/               # ← 현재 루트 app/
├── 04-ViewModel-Factory/      # ← 현재 viewModelFactory/
├── 05-Kotlin-Flow/            # ← 현재 KotlinFlow/
├── 06-AIDL-Service-Broadcast/ # ← AIDL_service_braodcast 가져옴
│   ├── README.md
│   └── AIDL/ (또는 server/, client/ 모듈)
├── 07-MVVM/
└── ...
```
- 번호 접두사(`NN-`)가 학습 순서다. 폴더 이름은 PascalCase-Kebab으로 맞춘다.
- 폴더 이름을 바꿀 때는 `git mv`를 써서 히스토리를 보존한다.

### 4.3 기준 버전 (새 예제와 Phase 0 정리에 적용)
- AGP와 Gradle wrapper, Kotlin, compileSdk/targetSdk, minSdk 24, JVM 17은 **Phase 0 시작 시점에 Android Studio 안정 버전이 만드는 기본값**으로 고정한다(PRD에는 값을 박아 두지 않는다. Phase 0 결과를 루트 README에 기록한다).
- 각 프로젝트는 `gradle/libs.versions.toml` 버전 카탈로그를 쓴다(하드코딩 금지).
- Room 등 어노테이션 프로세서는 **KSP**를 쓴다(kapt는 쓰지 않음).

## 5. 주제 README 템플릿 (AIDL README를 확장)

```markdown
# NN. <주제>

> 한 줄 요약: 무엇을, 왜 쓰는가

## 1. 개념
- 이 기술이 해결하는 문제 / 대안과 비교(표)

## 2. Setting
- gradle 설정, Manifest, 권한 (코드 블록)

## 3. 구현 단계
### Step 1 … Step N
- 단계마다 코드 조각 + 설명 (+ 필요하면 스크린샷)

## 4. 실행 결과
- 버튼/동작 → 기대 로그나 화면 (Logcat 태그 명시)

## 5. 이슈 사항 / 함정
- 실제로 겪은 오류 → 원인 → 해결 (AIDL README의 'clean 후 Stub 사라짐' 같은 것)

## 6. 면접 포인트
- "왜?" 질문 2~3개와 답의 요지

## 7. 참고
- 공식 문서 링크 (developer.android.com, kotlinlang.org)
```
- 스크린샷은 `NN-Topic/docs/images/`에 저장해 저장소 안에 둔다(GitHub user-attachments 링크에만 의존하지 않음).

## 6. 로드맵 (Phase = 세션 1개 = 목표 1개)

### Phase 0 — 저장소 정리 (선행 필수)
1. Android용 `.gitignore`를 추가하고, 추적 중인 `.gradle/`, `.idea/`, `local.properties`를 `git rm --cached`로 제외한다.
2. `Handler/MainActivity.kt`의 충돌 표시를 정리한다(Updated upstream 쪽을 살림). `HandlerThread.start()`를 보완한다.
3. 루트 `app/`(LiveData)를 독립 프로젝트 `03-LiveData/`로 만든다(settings, wrapper 추가). 루트에 남은 `gradle/`도 정리한다.
4. `DataBinding/` → `02-Coroutine-Basics/` 등 §4.2에 맞게 폴더 이름을 바꾼다. 잘못 들어간 README는 루트로 옮긴다.
5. 모든 프로젝트를 §4.3 기준 버전으로 맞춘다.
- **완료 기준**: 모든 폴더에서 `./gradlew assembleDebug`가 성공한다. `git ls-files`에 `.gradle/`, `.idea/`, `local.properties`가 없다.

### Phase 1 — AIDL 가져오기 + 보강
1. 히스토리를 보존해 가져온다:
   `git subtree add --prefix=06-AIDL-Service-Broadcast https://github.com/Gnoam-R/AIDL_service_braodcast.git main`
   (복사보다 좋은 점: 원본 커밋 3개가 남는다. 원본 저장소는 그대로 둔다. 원본에는 "이전됨" 안내만 추가할지 결정한다.)
2. §2.2 보강표를 반영한다. 서버/클라이언트를 분리해 진짜 IPC를 보여준다.
3. 기존 README를 §5 템플릿으로 확장한다(기존 내용과 스크린샷은 유지).
- **완료 기준**: 빌드가 성공한다. bind → add 결과가 화면에 표시된다 → unbind를 두 번 눌러도 크래시가 없다. 원격 프로세스를 kill하면 `onServiceDisconnected`/DeathRecipient 로그가 찍힌다.

### Phase 2 — 기존 예제 완성 + README
- 01 Handler/Looper, 02 Coroutine, 03 LiveData: 코드를 정리하고 README를 쓴다.
- 04 ViewModelFactory: §2.1 버그를 고친다(setupUI 호출, observer 구현, 어댑터 ID, room-compiler(KSP), 폐기 라이브러리 제거).
- 05 Kotlin Flow: 빠진 클래스를 채워 완성한다.
- **완료 기준**: 주제마다 실행 결과(§5-4)대로 동작하고 README 7개 절을 모두 채운다.

### Phase 3 이후 — 신규 주제 (한 Phase에 하나)
사용자가 지목한 주제를 우선한다(★). 나머지는 제안이며 순서를 바꿀 수 있다.

| # | 주제 | 핵심 내용 | 선행 |
|---|---|---|---|
| 07 ★ | **MVVM 패턴화** ✅ | View-ViewModel-Repository로 나누기, `UiState` sealed class, 단방향 데이터 흐름. **같은 화면을 "Activity에 모두 넣은 버전 → MVVM 버전"으로 리팩터링한 전후 비교**(커밋을 나눠 diff로 보여줌) | 04 |
| 08 ★ | **Kotlin Flow 적용** ✅ | cold/hot, `StateFlow`·`SharedFlow`, `stateIn`/`shareIn`, `repeatOnLifecycle`로 수집, 연산자(map/filter/combine/flatMapLatest/debounce), 예외 처리(`catch`/`retry`). **07의 LiveData를 StateFlow로 바꾸는 마이그레이션** | 05, 07 |
| 09 | Flow 테스트 ✅ | `kotlinx-coroutines-test`, `runTest`, Turbine으로 ViewModel 단위 테스트 | 08 |
| 10 | Hilt DI | 04의 수동 Factory를 Hilt로 교체한 전후 비교 | 07 |
| 11 | Room + Flow | DAO가 `Flow`를 반환, Repository에서 single source of truth | 08 |
| 12 | Service 심화 | Started/Bound/Foreground Service, Android 14 foregroundServiceType | 06 |
| 13 | Messenger IPC | AIDL과 비교(스레드, 복잡도) | 06 |
| 14 | BroadcastReceiver 심화 | 정적/동적 등록, exported, 암시적 브로드캐스트 제한 | 06 |
| 15 | WorkManager | 제약 조건, 주기 작업, Flow로 상태 관찰 | 08 |
| 16 | Jetpack Compose + ViewModel | `collectAsStateWithLifecycle`, 상태 끌어올리기 | 08 |
| 17 | MVI | MVVM과 비교, Intent/State/SideEffect | 07, 08 |
| 18 | Clean Architecture / 멀티모듈 | domain/data/presentation, UseCase | 10, 11 |
| 19 | **BLE** (✅ 2026-12-13) | Peripheral(GATT 서버·광고)과 Central(스캔·연결·read/write/notify) 앱 2개, GATT 작업 큐, Android 12+ 권한, 에뮬레이터 2대(netsim)로 검증 | — |
| 20 | BLE 보안과 페어링 | bonding, 암호화 특성, bond loss 처리 | 19 |
| 21 | Binder 심화 | 스레드 풀, 트랜잭션 버퍼와 `TransactionTooLargeException`, oneway, dumpsys | 06 |
| 22 | 프로세스와 메모리 | 프로세스 우선순위, LMK, 프로세스 죽음과 `SavedStateHandle` | 04 |
| 23 | 성능 분석 | StrictMode, ANR traces, Perfetto | 01, 02 |
| 24 | 권한·보안 모델 | 권한 등급, 패키지 가시성, PendingIntent, exported | 06, 19 |
| 25 | Android Automotive 차량 속성 ✅ | `CarPropertyManager`로 VHAL 속성 읽기·구독, 주행 중 UX 제한 → [25-Car-Property](../25-Car-Property) | 08 (실제로는 독립적으로 진행) |
| 26 | NDK / JNI 기초 | CMake, JNI, tombstone 읽기 | — |
| 27 | AOSP 포팅 실습 | Cuttlefish, device tree, AIDL HAL, init.rc, sepolicy (Linux 빌드 서버 필요) | 06, 21 |

> ★ 주제(07, 08)는 Phase 2 직후 바로 진행할 수 있다. 다른 신규 주제가 이 둘에 의존한다.
> 19~27은 2026-12-13에 추가했다. 번호는 학습 순서가 아니라 주제 ID다(19 BLE를 07보다 먼저 진행함). 고른 이유와 검증 가능성은 [docs/research/roadmap-gaps.md](research/roadmap-gaps.md), AOSP 포팅 조사는 [docs/research/aosp-porting.md](research/aosp-porting.md)에 있다.

## 7. 작업 규칙

- **브랜치**: Phase마다 `phase-N/<주제>` 브랜치 → PR → main에 머지.
- **커밋 메시지**: `feat(NN-topic): ...`, `fix(...)`, `docs(...)`, `chore(...)`(Conventional Commits)로 통일한다.
- **구현과 검증 분리**: 구현 세션과 리뷰/검증 세션을 나눈다(전역 규칙). 검증에서는 빌드, 실행 로그, README 절 체크리스트를 확인한다.
- **Phase 종료 시**: 루트 README 목차를 갱신한다. 프로젝트 `CLAUDE.md`(Phase 0에서 만듦)에 진행 기록을 남긴다.
- **외부 API 의존 최소화**: mock API가 사라질 때를 대비해, 네트워크 예제는 `FakeApiService`(로컬 JSON) 구현을 함께 둔다.

## 8. 완료 정의 (주제 1개 기준, DoD)
- [ ] `./gradlew assembleDebug` 성공 (새로 클론한 상태에서)
- [ ] README 7개 절을 모두 작성하고, 실행 결과 절의 동작을 직접 재현함
- [ ] 순수 로직(ViewModel 등)이 있으면 단위 테스트 1개 이상 통과
- [ ] 루트 README 목차에 링크 추가
- [ ] `.gradle/`, `.idea/`, `local.properties`, `build/`가 커밋되지 않음

## 9. 위험과 열린 질문

| 구분 | 내용 | 대응 |
|---|---|---|
| 결정 필요 | 구조 A안(독립 프로젝트)과 B안(단일 멀티모듈) 중 선택 | 권장 A |
| 결정 필요 | AIDL을 subtree로 가져올지(히스토리 보존), 단순 복사할지 | 권장 subtree. 원본 저장소를 보관(archive)할지 함께 결정 |
| 결정 필요 | 기존 폴더 이름을 바꿀지(외부 링크가 깨질 수 있음) | 개인 학습 저장소라 위험이 낮음. 바꾸는 쪽을 권장 |
| 결정 필요 | UI 기반: XML+ViewBinding 유지 vs Compose 전환 | 07·08은 기존 흐름을 이어 XML로 진행. Compose는 16번에서 따로 다룸 |
| 위험 | 외부 mock API 소멸 | Fake 구현을 함께 둠(§7) |
| 위험 | 버전 업그레이드 중 기존 예제 깨짐 | Phase 0에서 한 번에 올리고 완료 기준으로 검증 |
