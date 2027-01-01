# 08. Kotlin Flow 적용 — LiveData에서 StateFlow로, 그리고 연산자로 상태 선언하기

> [07-MVVM](../07-MVVM/README.md)의 사용자 목록 화면을 그대로 가져와 **LiveData를 StateFlow로** 바꾸고, 검색 기능을 더하면서 상태를 "직접 바꾸는 코드"에서 **"입력에서 계산되는 값"** 으로 바꿉니다. 네트워크는 1.5초 걸리는 가짜 API입니다.

| `ba` 검색 | 다크 모드로 재생성: 재요청 없이 그대로 |
|---|---|
| ![search](docs/images/2-search.png) | ![recreated](docs/images/3-recreated.png) |

## 0. 이 예제에서 하는 작업

| 순서 | 작업 | 커밋 | 파일 |
|---|---|---|---|
| 1 | 07의 최종 코드를 그대로 옮김 (출발점) | `3950cbe` | 전체 |
| 2 | LiveData → `StateFlow`, `observe` → `repeatOnLifecycle` | `d9226e1` | `UserViewModel.kt`, `MainActivity.kt` |
| 3 | 검색 추가: `debounce`, `combine`, `flatMapLatest`, `stateIn` | `9094061` | `UserViewModel.kt`, `data/` |
| 4 | `retry`로 재시도, `SharedFlow`로 일회성 메시지 | `da56ab1` | `UserRepository.kt`, `UserViewModel.kt`, `MainActivity.kt` |
| 5 | 리뷰에서 찾은 실패 설정 버그 수정, 메시지를 Snackbar로 (5-1 참고) | `fa47b73` | `UserViewModel.kt`, `MainActivity.kt` |
| 6 | 가상 시간으로 단위 테스트 | 각 커밋 | `UserRepositoryTest.kt`, `UserViewModelTest.kt` |

**단계별 diff 보기** (저장소 루트에서)

```bash
git diff 3950cbe d9226e1 -- 08-Flow/app
```
```bash
git diff d9226e1 9094061 -- 08-Flow/app
```
```bash
git diff 9094061 da56ab1 -- 08-Flow/app
```

05번과 나눠 다룹니다. `map`/`zip`/`flatMapConcat`/`onStart`의 기본은 [05-Kotlin-Flow](../05-Kotlin-Flow/README.md)에 있습니다.

## 1. 개념

### cold와 hot

| | cold `Flow` | hot `StateFlow` | hot `SharedFlow` |
|---|---|---|---|
| 언제 실행되나 | 수집할 때마다 처음부터 | 수집자와 상관없이 존재 | 수집자와 상관없이 존재 |
| 현재 값 | 없음 | 항상 하나 (초기값 필수) | 없음 (`replay`만큼 다시 줌) |
| 같은 값을 또 넣으면 | 그대로 나감 | **무시** | 그대로 나감 |
| 이 예제에서 | `repository.users()` | `uiState`, `query`, `request`, `favoriteIds` | `messages` |

### LiveData와 StateFlow

| | LiveData | StateFlow |
|---|---|---|
| 초기값 | 없어도 됨 | **필수** |
| 생명주기 | `observe`가 알아서 STARTED일 때만 전달 | 모름. `repeatOnLifecycle`로 감싸야 함 |
| 같은 값 | 다시 전달 | 무시 |
| 연산자 | `map`, `switchMap` 정도 | Flow 연산자 전부 |
| 의존성 | Android | 순수 Kotlin (테스트에 `InstantTaskExecutorRule`이 필요 없음) |

### 최종 흐름

```
query ──debounce──distinctUntilChanged─┐
                                       ├─combine─ flatMapLatest ─ stateIn ─▶ uiState ─▶ render
request (새로고침) ────────────────────┘              │
                                                      └ 요청 하나 = onStart(Loading) · map(Success) · catch(Error)
                          Repository:  flow{ api }.retry(2) ─┐
                          favoriteIds ───────────────────────┴─ combine
```

## 2. Setting

📁 `app/build.gradle.kts` (07에서 바뀐 것만)
```kotlin
implementation(libs.androidx.lifecycle.runtime.ktx)     // repeatOnLifecycle (livedata-ktx 대신)
// testImplementation(libs.androidx.arch.core.testing)  ← LiveData 가 없으니 필요 없다
```

## 3. 구현 단계

### Step 1. LiveData를 StateFlow로

📁 `UserViewModel.kt`, `MainActivity.kt` (`d9226e1`)
```kotlin
// 전
private val _uiState = MutableLiveData<UserUiState>()
viewModel.uiState.observe(this, ::render)

// 후
private val _uiState = MutableStateFlow<UserUiState>(UserUiState.Loading)   // 초기값이 꼭 필요하다
lifecycleScope.launch {
    repeatOnLifecycle(Lifecycle.State.STARTED) {
        viewModel.uiState.collect(::render)
    }
}
```

- `repeatOnLifecycle`은 STARTED가 되면 블록을 시작하고 STOPPED가 되면 취소합니다. 그냥 `launch { collect }`만 쓰면 화면이 가려져도 계속 수집합니다.

✅ **확인**: 07의 테스트 7개가 검증 내용을 바꾸지 않고 통과합니다. `InstantTaskExecutorRule`만 지웠습니다.

### Step 2. Repository를 Flow로

📁 `data/UserRepository.kt`
```kotlin
private val favoriteIds = MutableStateFlow<Set<Int>>(emptySet())        // hot

fun users(query: String, fail: Boolean = false): Flow<List<User>> =     // cold
    flow { emit(api.fetchUsers(query, fail)) }
        .retry(2) { e -> (e is IOException).also { if (it) delay(500) } }
        .combine(favoriteIds) { users, ids -> users.map { it.copy(isFavorite = it.id in ids) } }

fun toggleFavorite(id: Int) {
    favoriteIds.update { if (id in it) it - id else it + id }
}
```

- 07에서는 즐겨찾기를 누를 때마다 새 목록을 만들어 돌려주고 ViewModel이 상태에 다시 넣었습니다. 이제 `favoriteIds`만 바꾸면 `combine`이 마지막 목록과 합쳐 내보냅니다. 서버 요청은 다시 하지 않습니다.
- `retry`는 **위쪽 Flow를 다시 수집**합니다. cold라서 곧 재요청이 됩니다. `combine`보다 위에 두었으므로 즐겨찾기와는 상관이 없습니다.

### Step 3. 상태를 입력에서 계산하기

📁 `UserViewModel.kt`
```kotlin
val uiState: StateFlow<UserUiState> =
    combine(
        query.debounce { if (it.isEmpty()) 0L else 300L }.distinctUntilChanged(),
        request,
    ) { query, request -> loadUsers(query, request.takeFail()) }
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserUiState.Loading)

private fun loadUsers(query: String, fail: Boolean): Flow<UserUiState> =
    repository.users(query, fail)
        .map<_, UserUiState> { UserUiState.Success(it) }
        .onStart { emit(UserUiState.Loading) }
        .catch { e ->
            if (e !is IOException) throw e
            emit(UserUiState.Error("불러오지 못했습니다: ${e.message}"))
        }
```

07과 비교하면 `_uiState.value = ...`와 `loadJob?.cancel()`이 모두 없어졌습니다.

| 연산자 | 하는 일 | 07에서는 |
|---|---|---|
| `debounce` | 입력이 300ms 멈출 때까지 기다림 | — |
| `combine` | 검색어와 새로고침 중 하나만 바뀌어도 최신 값끼리 합침 | — |
| `flatMapLatest` | 새 입력이 오면 진행 중이던 요청을 취소하고 갈아탐 | `loadJob?.cancel()` |
| `stateIn` | cold Flow를 수집자들이 함께 쓰는 StateFlow로 바꿈 | `_uiState` |

`shareIn`은 `stateIn`의 SharedFlow 버전입니다. 현재 값이 필요 없을 때 씁니다(이 예제에서는 쓰지 않음).

✅ **확인** (logcat 태그 `FlowDemo`): `ba`를 빠르게 입력하면 요청이 한 번만 나갑니다. 지우고 `na`를 입력하면 앞 요청이 취소됩니다.
```
요청 시작 query='ba'          ← 'b' 요청은 없다 (debounce)
응답 query='ba'
요청 시작 query=''            ← 지우자마자 (빈 검색어는 기다리지 않음)
요청 취소 query=''            ← 0.37초 뒤 (flatMapLatest)
요청 시작 query='na'
```

### Step 4. 재시도와 에러

`catch`는 **요청 하나 안에** 둡니다. `flatMapLatest` 뒤에 두면 첫 실패에서 전체 흐름이 끝나 그다음 새로고침이 먹지 않습니다.

✅ **확인**: "실패하는 요청"을 누르면 1.5초 + 0.5초 간격으로 세 번 시도한 뒤에야 에러가 보입니다. 이어서 `gu`를 검색하면 정상으로 돌아옵니다.

![error](docs/images/4-error.png)

### Step 5. 한 번만 보여 줄 메시지

```kotlin
private val _messages = MutableSharedFlow<String>()   // replay = 0

repeatOnLifecycle(Lifecycle.State.STARTED) {
    launch { viewModel.uiState.collect(::render) }      // collect 는 끝나지 않으므로
    launch { viewModel.messages.collect(::showMessage) } // 각각 launch 한다
}
```

- 메시지를 `uiState`에 넣으면 재생성된 화면이 마지막 상태를 다시 받아 메시지가 또 뜹니다.
- 대신 **수집자가 없을 때 보낸 메시지는 사라집니다**(테스트로 확인). 결제 결과처럼 잃으면 안 되는 정보는 상태에 담아야 합니다.

✅ **확인**: ★를 누르면 한 번 뜨고, 다크 모드로 재생성한 뒤에는 다시 뜨지 않습니다.

![message](docs/images/1-message.png)

### Step 6. 가상 시간 테스트

```kotlin
/** 화면 역할. WhileSubscribed 라서 수집자가 없으면 아무 일도 일어나지 않는다. */
private fun TestScope.openScreen(): Job =
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

@Test
fun `요청 중에 검색어가 바뀌면 앞 요청은 취소된다 - flatMapLatest`() = runTest {
    openScreen(); passTime(1_000)
    vm.setQuery("a"); passTime(300 + 500)
    vm.setQuery("b"); passTime(300 + 1_000)
    assertEquals(listOf("", "a", "b"), api.started)
    assertEquals(listOf("", "b"), api.finished)
}
```

- `stateIn(WhileSubscribed)`는 **수집해야 움직입니다**. 테스트에서 `uiState.value`만 읽으면 영원히 `Loading`입니다.
- 시간을 `advanceTimeBy`로 넘기므로 5초를 기다리는 테스트도 바로 끝납니다.

✅ **확인**: `./gradlew testDebugUnitTest` → 13개 통과(Repository 4, ViewModel 9).

## 4. 실행 결과

환경: Pleos_Connect_v2_1_0 AVD (Android 14 automotive).

| 동작 | 결과 |
|---|---|
| `ba`를 빠르게 입력 | 요청 1번 |
| 요청 중 검색어 변경 | 앞 요청 취소, 마지막 결과만 표시 |
| 즐겨찾기 | 재요청 없이 ★, 메시지 1번 |
| 다크 모드로 재생성 | 재요청 없음, 검색어·★ 유지, 메시지 다시 안 뜸 |
| 다른 Activity로 2초 가렸다 돌아옴 (STOPPED 확인) | 재요청 없음 |
| 다른 Activity로 7초 가렸다 돌아옴 | **다시 요청** (`WhileSubscribed(5_000)`) |
| 실패하는 요청 | 3번 시도 뒤 에러 |
| 실패 뒤 검색 | 정상 결과 |
| 가려진 동안 프로세스 종료(`am kill`) 뒤 돌아옴 | 검색어와 결과는 복원, **★는 사라짐** |

**확인하지 못한 것**
- 실제 네트워크와 느린 기기에서의 동작.
- Android 15(API 35) 기기의 edge-to-edge 화면.

## 5. 이슈 사항 / 함정

### 5-1. 이번에 직접 겪은 것
- **StateFlow에 "명령"을 넣으면 값이 남는다**: "실패하는 요청"을 `Request(fail = true)`로 넣었더니, 그 뒤 검색어만 바꿔도 `combine`이 마지막 `Request`를 다시 써서 **모든 검색이 실패**했습니다. 코드 리뷰에서 발견해 테스트로 재현하고, 한 번 꺼내 쓰면 지워지게 고쳤습니다.
- **StateFlow는 같은 값을 무시한다**: `Request`를 data class로 만들면 초기값과 같은 `Request(false)`를 넣는 첫 새로고침부터 무시됩니다. 일반 class로 두어 매번 다른 값이 되게 했습니다.
- **5초 넘게 가려지면 다시 로딩된다**: `WhileSubscribed`가 위쪽을 멈췄다가 처음부터 다시 수집하기 때문입니다. 항상 유지하려면 `SharingStarted.Lazily`를 쓰지만, 그러면 화면이 안 보여도 위쪽이 계속 돕니다.
- **프로세스가 종료되면 ViewModel은 사라진다**: 검색어는 `EditText`가 스스로 복원해서 살아났습니다. 복원이 ViewModel보다 늦어서 빈 검색 요청이 한 번 시작됐다 취소됩니다.
- **이 차량 이미지에서는 Toast가 화면에 보이지 않았다**: `Toast.show()`까지 실행된 것은 로그로 확인했지만 화면에 나타나지 않아 Snackbar로 바꿨습니다. 이유는 확인하지 않았습니다.

### 5-2. 알려진 함정 (이번에 재현은 안 함)

| 증상 | 원인 | 대처 |
|---|---|---|
| 두 번째 `collect`가 실행되지 않음 | 첫 `collect`가 끝나지 않음 | 각각 `launch` |
| 한 번 실패한 뒤 아무 반응이 없음 | `catch`가 `flatMapLatest` 바깥에 있어 흐름이 끝남 | 안쪽 Flow에 `catch` |
| 취소가 에러로 표시되거나 무시됨 | `try/catch (e: Exception)`이 `CancellationException`을 삼킴 | 예상한 예외만 잡거나 다시 던짐 |

### 5-3. 이 예제가 단순화한 부분
- ★를 메모리에만 둡니다. 오래 남기려면 Room에 저장합니다(11번 주제).
- ViewModel이 검색어를 `SavedStateHandle`에 저장하지 않습니다. 저장하면 프로세스 복원 때의 불필요한 빈 요청도 없어집니다.
- `fail` 인자와 `takeFail()`은 실패를 재현하려는 데모용입니다.
- `debounce`와 `flatMapLatest`는 아직 각각 `FlowPreview`, `ExperimentalCoroutinesApi`라 `@OptIn`이 필요합니다.

## 6. 면접 포인트
- **Q. cold와 hot의 차이는?** cold는 수집할 때마다 처음부터 실행되고, hot은 수집자와 상관없이 존재하며 값을 공유합니다. `stateIn`/`shareIn`이 cold를 hot으로 바꿉니다.
- **Q. StateFlow와 SharedFlow는 언제 쓰나?** 화면 상태처럼 "지금 값"이 중요하면 StateFlow, 한 번 보여 줄 메시지처럼 사건이면 SharedFlow입니다. SharedFlow(`replay = 0`)는 수집자가 없으면 값을 잃습니다.
- **Q. LiveData 대신 StateFlow를 쓰면 주의할 점은?** 생명주기를 모르므로 `repeatOnLifecycle`이 필요하고, 초기값이 필수이며, 같은 값은 전달되지 않습니다.
- **Q. `WhileSubscribed(5_000)`에서 5초는 왜 두나?** 재생성 때 수집자가 잠깐 없어지는 동안 위쪽을 멈추지 않으려는 여유입니다. 화면을 오래 떠나면 멈춰서 자원을 아낍니다.
- **Q. 검색창에 `flatMapLatest`를 쓰는 이유는?** 새 검색어가 오면 이전 요청을 취소하므로, 늦게 온 옛 결과가 새 결과를 덮지 않습니다. `flatMapConcat`은 앞 요청이 끝날 때까지 기다리고 `flatMapMerge`는 동시에 돌려 순서가 섞일 수 있습니다.
- **Q. `catch`의 위치가 왜 중요한가?** 자기보다 위쪽 예외만 잡고, 잡은 뒤 그 Flow는 끝납니다. 그래서 요청마다 안쪽에 두어야 바깥 흐름이 살아 있습니다.

## 7. 참고
- [StateFlow와 SharedFlow](https://developer.android.com/kotlin/flow/stateflow-and-sharedflow)
- [Android에서 Flow 테스트](https://developer.android.com/kotlin/flow/test)
- [Flow (kotlinlang.org)](https://kotlinlang.org/docs/flow.html)
- 이 저장소: [05-Kotlin-Flow](../05-Kotlin-Flow/README.md), [07-MVVM](../07-MVVM/README.md)
