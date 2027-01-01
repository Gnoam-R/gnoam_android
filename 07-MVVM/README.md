# 07. MVVM — 같은 화면을 Activity 하나에서 View · ViewModel · Repository로 나누기

> 사용자 목록 화면을 먼저 **Activity 하나에 전부** 만들고, 세 번의 커밋으로 **MVVM**으로 바꿉니다. 같은 시나리오를 단계마다 에뮬레이터에서 돌려 무엇이 언제 해결되는지 비교했습니다. 상태는 LiveData로 다룹니다. StateFlow로 바꾸는 것은 08번 주제입니다.

★를 두 개 누른 뒤 다크 모드로 바꿔 Activity를 재생성한 직후입니다.

| 바꾸기 전 화면 | 리팩터링 전: 다시 로딩 | 리팩터링 후: 그대로 |
|---|---|---|
| ![favorite](docs/images/before-2-favorite.png) | ![before](docs/images/before-3-after-change.png) | ![after](docs/images/after-3-after-change.png) |

## 0. 이 예제에서 하는 작업

| 순서 | 작업 | 커밋 | 파일 |
|---|---|---|---|
| 1 | 화면을 Activity 하나에 모두 구현하고 문제를 재현 | `a8d42bb` | `MainActivity.kt` |
| 2 | 데이터 요청과 즐겨찾기 규칙을 Repository로 분리 | `a2a2ed4` | `data/User.kt`, `UserApi.kt`, `UserRepository.kt` |
| 3 | 화면 상태를 sealed `UserUiState`로 정의 | `7a2dfd6` | `UserUiState.kt` |
| 4 | 상태와 이벤트 처리를 ViewModel로 이동 | `7a2dfd6` | `UserViewModel.kt` |
| 5 | Activity는 이벤트 전달과 그리기만 | `7a2dfd6` | `MainActivity.kt` |
| 6 | 에뮬레이터 없이 단위 테스트 | `97ca8d8` | `UserRepositoryTest.kt`, `UserViewModelTest.kt` |

```
07-MVVM/app/src/main/java/com/gnoam/mvvm/
├── MainActivity.kt         View        이벤트를 넘기고 상태를 그린다
├── UserUiState.kt          상태        Loading / Success / Error
├── UserViewModel.kt        ViewModel   상태를 들고, 이벤트를 받아 바꾼다
└── data/
    ├── UserRepository.kt   Model       서버 목록 + 즐겨찾기 합치기
    ├── UserApi.kt          Model       인터페이스 + 가짜 구현(1.5초 지연, 실패 가능)
    └── User.kt
```

**리팩터링 과정을 diff로 보기** (저장소 루트에서)

```bash
git diff a8d42bb a2a2ed4 -- 07-MVVM/app
```
```bash
git diff a2a2ed4 7a2dfd6 -- 07-MVVM/app
```

## 1. 개념

### 데이터가 흐르는 방향

```
        이벤트 (load, toggleFavorite)          요청
  View ───────────────────────────▶ ViewModel ─────▶ Repository ─────▶ UserApi
  MainActivity ◀─────────────────── UserViewModel ◀── UserRepository ◀── (가짜 서버)
        상태 (LiveData<UserUiState>)           결과
```

- 이벤트는 위에서 아래로, 상태는 아래에서 위로만 흐릅니다(단방향 데이터 흐름). View가 상태를 직접 고치는 길이 없습니다.
- 의존도 한 방향입니다. ViewModel은 View를 모르고, Repository는 ViewModel을 모릅니다.

### 누가 무엇을 아는가

| | 아는 것 | 몰라야 하는 것 | 수명 |
|---|---|---|---|
| View (Activity) | 위젯, 상태를 그리는 법 | 데이터가 어디서 오는지 | 구성 변경마다 재생성 |
| ViewModel | 화면 상태, 이벤트 처리 | Activity, View, Context | 구성 변경을 넘어 유지 |
| Repository | 데이터 출처, 합치는 규칙 | 화면이 있는지 | 이 예제에서는 ViewModel과 같음 |

### MVC · MVP · MVVM

| | 화면과 로직의 연결 | 구성 변경 |
|---|---|---|
| Activity에 모두 (흔히 MVC라고 부름) | 연결이랄 것 없이 한 클래스 | 상태가 사라짐 |
| MVP | Presenter가 View 인터페이스를 **직접 호출** | Presenter를 살리려면 직접 처리해야 함 |
| MVVM | ViewModel은 상태만 내놓고 View가 **관찰** | `ViewModel`이 살아남아 새 View가 다시 관찰 |

## 2. Setting

📁 `app/build.gradle.kts`
```kotlin
implementation(libs.androidx.lifecycle.viewmodel.ktx)   // ViewModel, viewModelScope, viewModelFactory
implementation(libs.androidx.lifecycle.livedata.ktx)    // LiveData
implementation(libs.kotlinx.coroutines.android)

testImplementation(libs.junit)
testImplementation(libs.kotlinx.coroutines.test)        // runTest, setMain
testImplementation(libs.androidx.arch.core.testing)     // InstantTaskExecutorRule
```

권한은 없습니다. 네트워크 대신 `FakeUserApi`가 1.5초 지연 뒤 목록을 주거나 `IOException`을 던집니다. 로딩과 실패를 원할 때 재현하기 위해서입니다.

## 3. 구현 단계

### Step 1. (리팩터링 전) Activity 하나에 모두

📁 `MainActivity.kt` (`git show a8d42bb:07-MVVM/app/src/main/java/com/gnoam/mvvm/MainActivity.kt`)
```kotlin
class MainActivity : AppCompatActivity() {
    // 화면 상태가 Activity 필드에 흩어져 있다. Activity 가 재생성되면 모두 사라진다.
    private var users: List<Pair<Int, String>> = emptyList()
    private val favoriteIds = mutableSetOf<Int>()

    private fun load(fail: Boolean) {
        progress.visibility = View.VISIBLE       // 보이고 숨기는 조합을
        tvError.visibility = View.GONE           // 호출하는 곳마다 직접 맞춰야 한다
        listUsers.visibility = View.GONE
        lifecycleScope.launch {
            try {
                users = fetchUsers(fail)
                progress.visibility = View.GONE
                listUsers.visibility = View.VISIBLE
                showUsers()
            } catch (e: IOException) { /* 또 세 줄 맞추기 */ }
        }
    }
    private suspend fun fetchUsers(fail: Boolean): List<Pair<Int, String>> { /* 요청도 여기서 */ }
}
```

✅ **확인**: 평소에는 잘 동작합니다. 다크 모드로 바꿔 Activity를 재생성하면 문제가 보입니다.

| 재생성 직후: 다시 요청 | 1.5초 뒤: ★가 사라짐 |
|---|---|
| ![reload](docs/images/before-3-after-change.png) | ![lost](docs/images/before-4-after-change-settled.png) |

요청이 겹쳐도 문제가 생깁니다. 로딩 중에 "실패하는 요청"을 누르면 **목록과 에러가 함께 보입니다**. 앞 요청을 취소하지 않고, 성공과 실패가 서로의 위젯을 숨기지 않기 때문입니다.

![overlap](docs/images/before-6-overlap.png)

### Step 2. Repository로 데이터 분리

📁 `data/UserRepository.kt`
```kotlin
class UserRepository(private val api: UserApi) {
    private var users: List<User> = emptyList()
    private val favoriteIds = mutableSetOf<Int>()

    suspend fun loadUsers(fail: Boolean = false): List<User> {
        users = withFavorites(api.fetchUsers(fail))
        return users
    }
    fun toggleFavorite(id: Int): List<User> { /* 켜고 끈 뒤 합친 목록을 돌려준다 */ }
}
```

- "서버 목록에 즐겨찾기를 합친다"는 규칙이 화면 코드에서 빠졌습니다.
- `UserApi`는 인터페이스입니다. 테스트에서 지연과 실패를 마음대로 정하는 가짜로 바꿔 넣기 위해서입니다.

✅ **확인**: 같은 시나리오를 돌리면 **결과가 Step 1과 똑같습니다**. 여전히 다시 요청하고 ★가 사라집니다. Repository를 Activity가 들고 있어서 함께 버려지기 때문입니다. 계층을 나누는 것만으로는 구성 변경 문제가 풀리지 않습니다.

### Step 3. 화면 상태를 타입으로

📁 `UserUiState.kt`
```kotlin
sealed interface UserUiState {
    data object Loading : UserUiState
    data class Success(val users: List<User>) : UserUiState
    data class Error(val message: String) : UserUiState
}
```

- Step 1처럼 위젯을 따로 켜고 끄면 "목록이면서 에러" 같은 조합이 생깁니다. sealed로 묶으면 한 번에 하나만 됩니다.
- `when`에서 상태 하나를 빠뜨리면 컴파일 오류가 납니다.

### Step 4. ViewModel

📁 `UserViewModel.kt`
```kotlin
class UserViewModel(private val repository: UserRepository) : ViewModel() {
    private val _uiState = MutableLiveData<UserUiState>()
    val uiState: LiveData<UserUiState> = _uiState   // 밖에서는 읽기만 한다
    private var loadJob: Job? = null

    init { load() }

    fun load(fail: Boolean = false) {
        loadJob?.cancel()                           // 연달아 누르면 마지막 요청만 남긴다
        _uiState.value = UserUiState.Loading
        loadJob = viewModelScope.launch {
            _uiState.value = try {
                UserUiState.Success(repository.loadUsers(fail))
            } catch (e: IOException) {
                UserUiState.Error("불러오지 못했습니다: ${e.message}")
            }
        }
    }
}
```

- 첫 요청을 `onCreate`가 아니라 **`init`에서** 합니다. ViewModel은 한 번만 만들어지므로 재생성 때 다시 요청하지 않습니다.
- `lifecycleScope` 대신 `viewModelScope`를 씁니다. 재생성 중에도 요청이 이어집니다.
- `Exception`이 아니라 `IOException`만 잡습니다. `Exception`으로 잡으면 취소할 때 오는 `CancellationException`까지 에러 화면으로 바뀝니다.
- 생성자에 인자가 있어 Factory가 필요합니다. 04에서는 클래스로 직접 만들었고, 여기서는 `viewModelFactory { initializer { ... } }`를 씁니다.
- 이 단계는 순수한 이동이 아닙니다. `loadJob?.cancel()`을 더해 Step 1의 겹친 요청 버그도 고쳤습니다. 이제 마지막 요청의 결과만 보입니다.

### Step 5. View는 전달하고 그리기만

📁 `MainActivity.kt`
```kotlin
// 이벤트: View → ViewModel
findViewById<Button>(R.id.bt_refresh).setOnClickListener { viewModel.load() }

// 상태: ViewModel → View
viewModel.uiState.observe(this, ::render)

private fun render(state: UserUiState) {
    progress.isVisible = state is UserUiState.Loading
    tvError.isVisible = state is UserUiState.Error
    listUsers.isVisible = state is UserUiState.Success
    when (state) { /* 상태별 내용 채우기 */ }
}
```

- 위젯을 보이고 숨기는 코드가 `render` **한 곳**에만 있습니다.
- LiveData는 새 관찰자가 STARTED가 되면 마지막 값을 줍니다. 그래서 재생성된 Activity가 이전 화면을 그립니다. `observe`를 부른 줄에서 바로 그려지는 것은 아니므로, `onCreate`의 다음 줄에서 화면이 채워졌다고 가정하면 안 됩니다.

✅ **확인**: 재생성해도 요청 없이 ★가 유지됩니다(맨 위 세 번째 스크린샷). 에러 화면도 유지됩니다.

![error](docs/images/before-5-error.png)

### Step 6. 단위 테스트

📁 `app/src/test/java/com/gnoam/mvvm/`
```kotlin
@Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())   // viewModelScope 가 쓰는 Main 을 교체

@Test
fun `연달아 불러오면 앞 요청은 취소되고 마지막 요청만 끝난다`() = runTest {
    val vm = viewModel()          // 첫 요청(1초)
    advanceTimeBy(500)
    vm.load(fail = true)          // 두 번째 요청
    advanceTimeBy(600)            // 첫 요청이 살아 있었다면 끝났을 시각
    assertEquals(UserUiState.Loading, vm.uiState.value)
    advanceUntilIdle()
    assertEquals(1, api.finished)
}
```

✅ **확인**: `./gradlew testDebugUnitTest` → 7개 통과(Repository 2, ViewModel 5). 리팩터링 전에는 이 로직이 Activity 안에 있어 에뮬레이터 없이 검증할 수 없었습니다.

## 4. 실행 결과

환경: Pleos_Connect_v2_1_0 AVD (Android 14 automotive). 구성 변경은 `adb shell cmd uimode night yes` / `no`로 냈습니다. Logcat 태그는 `MVVM`입니다.

세 단계의 APK에 같은 시나리오를 돌렸습니다: 실행 → ★ 2개 → 재생성 → 실패하는 요청 → 재생성 → 새로고침 0.3초 뒤 재생성 → 재생성.

| 확인 항목 | 1단계 Activity에 모두 | 2단계 Repository만 분리 | 3단계 MVVM |
|---|---|---|---|
| `fetchUsers 요청 시작` 횟수 | 7 | 7 | **3** (최초 1 + 버튼 2) |
| 재생성 뒤 ★ | 사라짐 | 사라짐 | **유지** |
| 재생성 뒤 에러 화면 | 사라지고 다시 요청 | 사라지고 다시 요청 | **유지** |
| 요청 중 재생성 | 처음부터 다시 요청 | 처음부터 다시 요청 | **같은 요청이 이어져 1.5초 만에 완료** |
| 로딩 중 다른 요청을 눌렀을 때 | 목록과 에러가 함께 보임 | (따로 실행하지 않음, 같은 코드) | **마지막 요청 결과만** |
| `MainActivity.kt` 줄 수 | 89 | 82 | 66 |

3단계 로그입니다. Activity는 매번 새 객체이고 ViewModel은 끝까지 같은 객체입니다.
```
fetchUsers 요청 시작
onCreate Activity@70201286  ViewModel@134837957
fetchUsers 응답
onCreate Activity@149713992 ViewModel@134837957     ← 재생성, 요청 없음
```

**확인하지 못한 것**
- 시스템이 프로세스를 종료한 뒤 되살아나는 경우. ViewModel도 함께 사라지므로 ★를 잃을 것으로 봅니다(⚠ 재현하지 않음, 5-2 참고).
- Android 15(API 35) 기기의 edge-to-edge 화면. `targetSdk 35`라 시스템 바 영역을 `fitsSystemWindows`로 피하게 했지만, 확인한 기기는 API 34입니다.
- 실제 회전. 이 에뮬레이터에서는 다크 모드 전환으로 재생성을 대신했습니다.

## 5. 이슈 사항 / 함정

### 5-1. 이번에 직접 확인한 것
- **Repository만 만들어서는 상태가 유지되지 않는다**: 2단계 결과가 1단계와 같았습니다. 상태를 누가 들고 있는지(수명)가 핵심입니다.
- **요청이 겹치면 상태도 겹친다**: 코드 리뷰에서 지적받아 1단계 APK로 재현했습니다. 실패 → 새로고침, 새로고침 → 실패 두 순서 모두 목록과 에러가 함께 보였습니다.
- **(테스트 도구) `uiautomator dump` 직후의 탭이 유실됨**: 스크립트로 탭할 때 첫 탭이 한 번 반영되지 않았습니다. 하나씩 눌러 보면 모두 정상이었고, 0.6초 기다린 뒤에는 재현되지 않았습니다.

### 5-2. 이 예제가 단순화한 부분
- ★는 메모리에만 있습니다. 앱을 끄면 사라집니다. 오래 남겨야 하면 Room 등에 저장합니다(11번 주제).
- 프로세스가 종료돼도 복원해야 하는 작은 화면 상태는 `SavedStateHandle`에 둡니다.
- Repository를 ViewModel Factory에서 만듭니다. 여러 화면이 같은 데이터를 쓰면 앱 범위로 하나만 두고 주입합니다(10번 Hilt).
- `fail` 인자는 실패를 재현하려고 넣은 데모용입니다.
- 다시 불러올 때 기존 목록을 지우고 로딩만 보여 줍니다. 목록을 둔 채 새로고침 표시를 하려면 `Success`에 필드를 더해야 합니다.

## 6. 면접 포인트
- **Q. MVVM에서 각 계층의 책임은?** View는 상태를 그리고 이벤트를 넘깁니다. ViewModel은 화면 상태를 들고 이벤트를 처리합니다. Model(Repository)은 데이터 출처와 규칙을 압니다.
- **Q. MVP와 가장 큰 차이는?** Presenter는 View 인터페이스를 직접 호출하지만, ViewModel은 View를 모르고 상태만 내놓습니다. 그래서 View가 바뀌어도 그대로 살아남을 수 있습니다.
- **Q. ViewModel이 Activity나 View를 참조하면 안 되는 이유는?** ViewModel이 더 오래 삽니다. 재생성 뒤에도 옛 Activity를 붙잡아 메모리가 샙니다. Application Context는 앱과 수명이 같아 누수되지 않습니다.
- **Q. 구성 변경 때 재요청을 막는 방법은?** 첫 요청을 ViewModel의 `init`에서 하고 상태를 ViewModel에 둡니다. Repository를 분리하는 것만으로는 막지 못합니다.
- **Q. UiState를 sealed로 만드는 이유는?** 불가능한 상태 조합을 타입으로 막고, `when`이 모든 상태를 다루는지 컴파일러가 검사합니다.
- **Q. ViewModel은 프로세스 종료에도 살아남나?** 아니요. 구성 변경만 넘습니다. 프로세스 종료까지 대비하려면 `SavedStateHandle`이나 저장소가 필요합니다.

## 7. 참고
- [앱 아키텍처 가이드](https://developer.android.com/topic/architecture)
- [UI 레이어와 단방향 데이터 흐름](https://developer.android.com/topic/architecture/ui-layer)
- [ViewModel 개요](https://developer.android.com/topic/libraries/architecture/viewmodel)
- 이 저장소: [03-LiveData](../03-LiveData/README.md), [04-ViewModel-Factory](../04-ViewModel-Factory/README.md)
