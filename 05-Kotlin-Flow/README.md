# 05. Kotlin Flow — 연산자 · StateFlow · Room

> 값을 여러 번 비동기로 내보내는 스트림입니다. 네트워크와 DB 호출을 Flow로 감싸고 연산자로 조합한 뒤, 화면에는 `StateFlow` 하나만 노출합니다.

![처음 화면](docs/images/00-idle.png)

## 0. 이 예제에서 하는 작업

| 순서 | 작업 | 파일 |
|---|---|---|
| 1 | KSP·ViewBinding 켜기, Retrofit·Room·lifecycle·테스트 의존성, INTERNET 권한 | `app/build.gradle.kts`, `AndroidManifest.xml` |
| 2 | 네트워크 데이터 소스를 cold Flow로 | `api/ApiService.kt`, `api/ApiHelper(Impl).kt`, `api/RetrofitBuilder.kt` |
| 3 | Room(suspend DAO) 데이터 소스를 cold Flow로, 빌드해서 `_Impl` 생성 확인 | `data/local/` |
| 4 | 화면 상태 `UiState` (sealed interface)와 Entity↔API 변환 | `ui/UiState.kt`, `ui/Mappers.kt` |
| 5 | ViewModel: 연산자(map/zip/flatMapConcat)로 예제 5개 조합 | `ui/FlowExamplesViewModel.kt` |
| 6 | 공통 처리: `onStart`(Loading), `catch`(Error), 이전 요청 취소 | `ui/FlowExamplesViewModel.kt` |
| 7 | `viewModelFactory` DSL로 Factory | `ui/FlowExamplesViewModel.kt` (companion) |
| 8 | 화면: 버튼 6개 + `repeatOnLifecycle`로 수집 + `ListAdapter` | `MainActivity.kt`, `ui/ApiUserAdapter.kt`, `res/layout/` |
| 9 | 가상 시간으로 ViewModel 테스트 | `FlowExamplesViewModelTest.kt` |

```
05-Kotlin-Flow/app/src/main/java/com/gnoam/kotlin_flow/
├── MainActivity.kt                       ← 버튼 → viewModel.loadXxx(), uiState 수집해서 render
├── api/        ApiService · ApiUser · RetrofitBuilder · ApiHelper · ApiHelperImpl
├── data/local/ entity/User · UserDao · AppDatabase · DatabaseBuilder · DatabaseHelper(Impl)
└── ui/         UiState · Mappers · FlowExamplesViewModel · ApiUserAdapter
```

## 1. 개념

| | cold Flow (`flow {}`) | hot `StateFlow` |
|---|---|---|
| 실행 시점 | `collect`할 때마다 **처음부터** 실행 | 수집자가 없어도 값을 가지고 있음 |
| 값 | 0개 이상 | 항상 **현재 값 하나** (초기값 필수, 같은 값은 다시 안 보냄) |
| 이 예제에서 | `ApiHelper`, `DatabaseHelper` (데이터 소스) | `FlowExamplesViewModel.uiState` (화면 상태) |

```
버튼 → ViewModel.loadXxx() → run(Flow<UiState>)
          source.onStart { Loading }.catch { Error }.collect { _uiState.value = it }
                                                           │
Activity ← repeatOnLifecycle(STARTED) { uiState.collect(::render) }
```

이 예제에서 쓴 연산자:

| 연산자 | 예제 | 의미 |
|---|---|---|
| `map` | single | 값 변환 |
| `zip` | zip | 두 Flow를 **동시에** 수집해 짝을 맞춰 합침 |
| `flatMapConcat` | series, room | 앞 값이 나온 **뒤에** 그 값으로 다음 Flow를 실행 (순차) |
| `onStart` | 공통 | 수집이 시작될 때 먼저 `Loading`을 내보냄 |
| `catch` | 공통 | **위쪽(upstream)** 의 예외를 잡아 `Error` 값으로 바꿈 |

## 2. Setting

```kotlin
plugins { alias(libs.plugins.ksp) }
dependencies {
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)   // viewModelScope, viewModelFactory DSL
    implementation(libs.androidx.lifecycle.runtime.ktx)     // repeatOnLifecycle
    implementation(libs.retrofit); implementation(libs.converter.gson)
    implementation(libs.androidx.room.runtime); implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    testImplementation(libs.kotlinx.coroutines.test)
}
```
```kotlin
android { buildFeatures { viewBinding = true } }
```
📁 `app/src/main/AndroidManifest.xml`
```xml
<uses-permission android:name="android.permission.INTERNET" />
```

빌드(`./gradlew assembleDebug`)하면 다음 파일이 생성됩니다. Room DAO가 `suspend`이므로 생성된 `getAll`은 `Continuation`을 받는 형태가 됩니다.
```
app/build/generated/data_binding_base_class_source_out/debug/out/com/gnoam/kotlin_flow/databinding/ActivityMainBinding.java
app/build/generated/data_binding_base_class_source_out/debug/out/com/gnoam/kotlin_flow/databinding/ItemLayoutBinding.java
app/build/generated/ksp/debug/java/com/gnoam/kotlin_flow/data/local/AppDatabase_Impl.java
app/build/generated/ksp/debug/java/com/gnoam/kotlin_flow/data/local/UserDao_Impl.java
```
```java
public final class UserDao_Impl implements UserDao {
    ... return "INSERT OR REPLACE INTO `User` (`id`,`name`,`email`,`avatar`) VALUES (?,?,?,?)";
    public Object getAll(final Continuation<? super List<User>> $completion) {
        final String _sql = "SELECT * FROM user"; ...
    }
}
```

## 3. 구현 단계

### Step 1. 데이터 소스를 cold Flow로
📁 `api/ApiHelperImpl.kt`, `data/local/UserDao.kt`, `data/local/DatabaseHelperImpl.kt`
```kotlin
@Dao interface UserDao {
    @Query("SELECT * FROM user") suspend fun getAll(): List<User>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAll(users: List<User>)
    @Query("DELETE FROM user") suspend fun deleteAll()
}

class ApiHelperImpl(private val apiService: ApiService) : ApiHelper {
    override fun getUsers() = flow { emit(apiService.getUsers()) }   // Retrofit suspend
}
class DatabaseHelperImpl(private val db: AppDatabase) : DatabaseHelper {
    override fun getUsers() = flow { emit(db.userDao().getAll()) }    // suspend DAO
}
```
DAO를 `suspend`로 만들면 Room이 자체 쿼리 스레드에서 실행합니다. 그래서 [04](../04-ViewModel-Factory)처럼 `flowOn(IO)`를 붙이지 않아도 됩니다.

### Step 2. 화면 상태를 sealed interface로
📁 `ui/UiState.kt`
```kotlin
sealed interface UiState {
    data object Idle : UiState
    data object Loading : UiState
    data class Success(val users: List<ApiUser>, val from: String) : UiState
    data class Error(val message: String) : UiState
}
```

### Step 3. ViewModel: 연산자 조합
📁 `ui/FlowExamplesViewModel.kt`
```kotlin
fun loadSingle() = run(apiHelper.getUsers().map { UiState.Success(it, "network: users") })

fun loadParallel() = run(
    apiHelper.getUsers().zip(apiHelper.getMoreUsers()) { users, more -> UiState.Success(users + more, …) }
)

fun loadSeries() = run(
    apiHelper.getUsers().flatMapConcat { users ->
        apiHelper.getMoreUsers().map { more -> UiState.Success(users + more, …) }
    }
)

fun loadWithRoomCache() = run(
    dbHelper.getUsers().flatMapConcat { cached ->
        if (cached.isEmpty()) apiHelper.getUsers().flatMapConcat { remote ->
            dbHelper.insertAll(remote.map { it.toEntity() }).map { UiState.Success(remote, "network → DB 저장") }
        } else flowOf(UiState.Success(cached.map { it.toApiUser() }, "DB 캐시"))
    }
)
```

### Step 4. 공통 처리: Loading, Error, 이전 요청 취소
📁 `ui/FlowExamplesViewModel.kt`
```kotlin
private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
val uiState: StateFlow<UiState> = _uiState.asStateFlow()

private fun run(source: Flow<UiState>) {
    loadJob?.cancel()                                   // 버튼을 연달아 누르면 앞 요청을 취소
    loadJob = viewModelScope.launch {
        source
            .onStart { emit(UiState.Loading) }
            .catch { e -> emit(UiState.Error(e.message ?: e.toString())) }
            .collect { _uiState.value = it }
    }
}
```

### Step 5. Factory: `viewModelFactory` DSL
📁 `ui/FlowExamplesViewModel.kt` (companion object), `MainActivity.kt`
```kotlin
val Factory = viewModelFactory {
    initializer {
        val app = checkNotNull(this[APPLICATION_KEY])
        FlowExamplesViewModel(ApiHelperImpl(RetrofitBuilder.apiService),
                              DatabaseHelperImpl(DatabaseBuilder.getInstance(app)))
    }
}
// Activity
viewModel = ViewModelProvider(this, FlowExamplesViewModel.Factory)[FlowExamplesViewModel::class.java]
```
[04](../04-ViewModel-Factory)의 `isAssignableFrom` 분기 대신, `CreationExtras`에서 Application을 꺼냅니다.

### Step 6. 화면: `repeatOnLifecycle`로 수집
📁 `MainActivity.kt`, `ui/ApiUserAdapter.kt`, `res/layout/activity_main.xml`(버튼 `bt_single`·`bt_parallel`·`bt_series`·`bt_room`·`bt_clear`·`bt_error`, `tv_state`, `progressBar`, `recyclerView`)
```kotlin
lifecycleScope.launch {
    repeatOnLifecycle(Lifecycle.State.STARTED) {    // onStop에서 수집 취소, onStart에서 다시 수집
        viewModel.uiState.collect(::render)
    }
}
```
목록은 `ListAdapter` + `DiffUtil`이 그립니다. `submitList`만 부르면 바뀐 항목만 갱신합니다.

### Step 7. 테스트: 가상 시간으로 동시/순차 확인
📁 `app/src/test/java/com/gnoam/kotlin_flow/FlowExamplesViewModelTest.kt`
```kotlin
@Test fun `zip 은 두 요청을 동시에 실행해 1초, series 는 차례로 실행해 2초`() = runTest(dispatcher) {
    vm.loadParallel(); advanceUntilIdle(); assertEquals(1_000L, currentTime - t0)
    vm.loadSeries();   advanceUntilIdle(); assertEquals(2_000L, currentTime - t1)
}
```

## 4. 실행 결과

아래는 2026-12-13 API 34 에뮬레이터에서 직접 확인한 결과입니다(mock API: `users` 100명, `more-users` 10명, `error`는 404).

| 버튼 | 화면 상태 |
|---|---|
| (시작) | `Idle — 버튼을 눌러 보세요` |
| single | `Success: 100명 (network: users)` |
| zip | `Success: 110명 (network: zip(users, more-users))` |
| series | `Success: 110명 (network: users → more-users)` |
| clear db → room | `Success: 100명 (network → DB 저장)` |
| room 한 번 더 | `Success: 100명 (DB 캐시)` |
| error | `Error: HTTP 404` |

| single | zip | series |
|---|---|---|
| ![single](docs/images/01-single.png) | ![zip](docs/images/02-zip.png) | ![series](docs/images/03-series.png) |

| clear db → room (network) | room 한 번 더 (DB 캐시) | error |
|---|---|---|
| ![room network](docs/images/04-room-network.png) | ![room cache](docs/images/05-room-cache.png) | ![error](docs/images/06-error.png) |

실행 명령:
```bash
cd 05-Kotlin-Flow && ./gradlew installDebug testDebugUnitTest
```

단위 테스트: `FlowExamplesViewModelTest` 5개 통과.
- Idle → Loading → Success
- zip 1초 / series 2초
- room: 처음엔 network, 두 번째는 DB (API 호출 1회)
- 예외 → Error
- 새 요청이 이전 요청을 취소

**확인하지 못한 것**:
- `Loading` 상태는 화면에서 너무 짧아 캡처하지 못했습니다(단위 테스트로 확인).
- `repeatOnLifecycle`이 onStop에서 수집을 멈추는지는 기기에서 따로 확인하지 않았습니다.

## 5. 이슈 사항 / 함정

첫 줄은 원래 코드에서, 넷째 줄은 단위 테스트로 확인했습니다. 나머지는 Flow의 문서화된 동작으로, 이 예제에서 따로 재현하지는 않았습니다.

| 증상 | 원인 | 해결 |
|---|---|---|
| 원래 프로젝트가 빌드되지 않음 | 없는 `ApiUserAdapter`를 참조, 구현체 없음, Activity와 ViewModel이 비어 있음 | 이번에 완성. 미완성 `singlenetwork/`는 하나의 화면으로 합침 |
| `catch`를 `collect` 뒤에 두면 예외를 못 잡음 | `catch`는 **자기보다 위쪽**에서 난 예외만 잡음 | `collect` 앞에 둠 |
| `lifecycleScope.launch { flow.collect {} }`만 쓰면 화면이 안 보일 때도 계속 수집 | `launch`는 DESTROYED에서만 취소됨 | `repeatOnLifecycle(STARTED)` |
| 버튼을 빠르게 두 번 누르면 늦게 온 앞 요청의 결과가 화면을 덮음 | 이전 수집이 살아 있음 | `loadJob?.cancel()` (테스트로 확인) |
| `zip`인데 한쪽이 빈 Flow면 아무것도 안 나옴 | `zip`은 짝이 맞아야 내보냄. 한쪽이 끝나면 전체가 끝남 | 독립적으로 최신 값을 합치려면 `combine` |
| `flatMapConcat` 경고 | `@ExperimentalCoroutinesApi` | `@OptIn` |

## 6. 면접 포인트

- **Q. cold Flow와 hot Flow의 차이는?**
  cold는 수집할 때마다 생산자 블록이 새로 실행됩니다(수집자 1명당 실행 1번). hot(`StateFlow`, `SharedFlow`)은 수집자와 상관없이 존재하고, 여러 수집자가 같은 값을 나눠 받습니다. cold를 hot으로 바꾸려면 `stateIn`과 `shareIn`을 씁니다.
  - 꼬리 질문: `StateFlow`와 `SharedFlow`는 어떻게 고르나요? 상태(최신 값 하나, 초기값, 중복 제거)는 StateFlow, 이벤트(replay와 버퍼 설정, 같은 값도 다시 보냄)는 SharedFlow입니다.
- **Q. `flatMapConcat`, `flatMapMerge`, `flatMapLatest`의 차이는?** concat은 순차, merge는 동시(순서 보장 없음), latest는 새 값이 오면 **이전 내부 Flow를 취소**합니다(검색어 입력에 적합).
- **Q. `flowOn`은 무엇을 바꾸나요?** **위쪽(upstream)** 연산이 실행될 디스패처를 바꿉니다. `collect`는 수집하는 코루틴의 컨텍스트에서 그대로 실행됩니다(컨텍스트 보존 원칙). `flow {}` 안에서 `withContext`로 `emit`하면 예외가 납니다.
- **Q. LiveData 대신 StateFlow를 쓰는 이유는?** 연산자가 풍부하고 순수 Kotlin이라 테스트가 쉽습니다. 대신 생명주기는 `repeatOnLifecycle`로 직접 처리해야 합니다.

## 7. 참고
- [Kotlin flows on Android](https://developer.android.com/kotlin/flow)
- [StateFlow and SharedFlow](https://developer.android.com/kotlin/flow/stateflow-and-sharedflow)
- [A safer way to collect flows (repeatOnLifecycle)](https://developer.android.com/topic/libraries/architecture/coroutines#restart)
- [Asynchronous Flow (kotlinlang.org)](https://kotlinlang.org/docs/flow.html)
- [Testing Kotlin flows on Android](https://developer.android.com/kotlin/flow/test)
