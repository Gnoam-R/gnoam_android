# 09. Flow 테스트 — runTest와 Turbine으로 ViewModel 검증하기

> [08-Flow](../08-Flow/README.md)의 앱 코드는 **동작을 바꾸지 않고**, 테스트만 [Turbine](https://github.com/cashapp/turbine)으로 다시 씁니다. 그리고 앱에 버그 18개를 일부러 넣어 **두 방식이 각각 몇 개를 잡는지** 비교합니다.

| | 08 방식 (`uiState.value` 확인) | 09 방식 (Turbine) |
|---|---|---|
| 잡은 버그 | 12 / 18 | 처음 17 / 18 → 보강 뒤 **18 / 18** |
| 놓친 것 | 주로 잠깐 나왔다 사라지는 상태 | 늦게 시작하는 요청 (`awaitItem`이 시간을 넘겨 버림) |

![report](docs/images/1-report.png)

## 0. 이 예제에서 하는 작업

| 순서 | 작업 | 커밋 | 파일 |
|---|---|---|---|
| 1 | 08의 앱 코드와 테스트를 그대로 옮김 (출발점) | `f2bc2d9` | 전체 |
| 2 | 공유 카탈로그에 Turbine 추가 | `ef1baf7` | `gradle/libs.versions.toml` |
| 3 | `MainDispatcherRule`, `FakeApi` 분리, 테스트를 Turbine으로 다시 작성 | `dc02de4` | `app/src/test/` |
| 4 | 버그를 일부러 넣어 테스트가 잡는지 확인하고, 놓친 것을 보강 | `ab32578` | `app/src/test/`, 4절 표 |

**전후 비교** (저장소 루트에서)

```bash
git diff f2bc2d9 dc02de4 -- 09-Flow-Test/app
```
```bash
git diff dc02de4 ab32578 -- 09-Flow-Test/app
```

```
app/src/test/java/com/gnoam/flowtest/
├─ MainDispatcherRule.kt     Dispatchers.Main 교체
├─ FakeApi.kt                요청을 기록하는 가짜 서버
├─ FlowTestBasicsTest.kt     도구의 동작 확인 (앱과 무관)
├─ UserRepositoryTest.kt     cold Flow, retry
└─ UserViewModelTest.kt      StateFlow, SharedFlow
```

## 1. 개념

### 왜 `value`만 보면 부족한가

```
실제로 나온 상태   Success(목록) → Success(빈 목록) → Success(★ 목록)
                                   ↑ 화면이 깜빡인다
value 로 확인                                         ✅ 통과
Turbine 으로 확인                  ❌ 실패
```

`uiState.value`는 **마지막 값**만 보여 줍니다. Turbine은 나온 값을 차례로 쌓아 두고, 블록이 끝날 때까지 도착한 값 중 확인하지 않은 것이 있으면 테스트를 실패시킵니다.

### 도구

| 도구 | 하는 일 |
|---|---|
| `runTest` | 가상 시간으로 코루틴 테스트를 실행. `delay(5_000)`도 바로 끝남 |
| `StandardTestDispatcher` | 새 코루틴을 줄 세워 두고 나중에 실행. 실제 Main과 비슷함 |
| `UnconfinedTestDispatcher` | 새 코루틴을 바로 실행. 값을 놓치지 말아야 하는 수집자에 씀 |
| `Dispatchers.setMain` | JVM에는 없는 Android의 Main을 대신함 |
| Turbine `test { }` | Flow를 수집하며 값을 하나씩 꺼내 확인 |

### Turbine에서 쓰는 함수

| 함수 | 뜻 |
|---|---|
| `awaitItem()` | 다음 값을 기다려 꺼냄. 기다리는 동안 가상 시간이 흐름 |
| `awaitError()` / `awaitComplete()` | 예외 / 정상 종료를 기다림 |
| `expectNoEvents()` | 지금까지 온 것이 없는지 확인. **기다리지 않음** |
| `skipItems(n)` | 관심 없는 값 n개를 넘김 |
| `testIn(scope)` | Flow 여러 개를 함께 볼 때 (`turbineScope` 안에서) |

## 2. Setting

📁 `gradle/libs.versions.toml`, `app/build.gradle.kts`
```toml
turbine = "1.2.0"   # coroutines 1.9.0 으로 빌드된 버전
```
```kotlin
testImplementation(libs.kotlinx.coroutines.test)
testImplementation(libs.turbine)
```

1.2.1이 더 최신이지만 coroutines 1.10.2에 의존합니다. 넣으면 테스트에서만 coroutines 버전이 올라가 앱과 달라지므로 1.2.0을 골랐습니다.

## 3. 구현 단계

### Step 1. Main을 바꾸는 Rule

📁 `MainDispatcherRule.kt`
```kotlin
class MainDispatcherRule(private val dispatcher: TestDispatcher = StandardTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}
```

- 08에서는 `@Before`/`@After`로 했습니다. Rule로 빼면 ViewModel 테스트마다 한 줄이면 됩니다.
- 이 뒤에 부른 `runTest`는 Main의 스케줄러를 함께 씁니다. 그래서 ViewModel의 `debounce(300)`과 테스트의 `delay(300)`이 **같은 시계**를 봅니다.

### Step 2. 도구가 어떻게 움직이는지 확인

📁 `FlowTestBasicsTest.kt`
```kotlin
backgroundScope.launch { state.collect { seen += it } }   // Standard
runCurrent()
state.value = 1
state.value = 2
runCurrent()
assertEquals(listOf(0, 2), seen)                          // 1 을 놓쳤다

state.test {                                              // Turbine 은 Unconfined 로 수집
    state.value = 1
    state.value = 2
    assertEquals(listOf(0, 1, 2), List(3) { awaitItem() })
}
```

✅ **확인**: 같은 StateFlow라도 수집하는 쪽의 디스패처에 따라 보이는 값이 다릅니다.

### Step 3. 상태가 바뀌는 순서를 그대로 적기

📁 `UserViewModelTest.kt`
```kotlin
// 전 (08): 시간을 직접 넘기고 마지막 값만 본다
openScreen()
vm.refresh(fail = true); passTime(3 * 1_000 + 2 * 500)
assertEquals(Error("불러오지 못했습니다: boom"), vm.uiState.value)

// 후 (09): 나와야 하는 상태를 순서대로 적는다
vm.uiState.test {
    skipItems(2)                                   // 첫 Loading, Success
    vm.refresh(fail = true)
    assertEquals(Loading, awaitItem())
    val startedAt = currentTime
    assertEquals(Error("불러오지 못했습니다: boom"), awaitItem())
    assertEquals(3 * 1_000L + 2 * 500L, currentTime - startedAt)
}
```

- `openScreen()`과 `passTime()`이 필요 없어졌습니다. `test { }`가 열려 있는 동안이 곧 화면이 떠 있는 동안입니다.
- 시간은 `awaitItem()`이 알아서 흘려보냅니다. 편하지만 **늦게 와도 통과**하므로, 걸린 시간이 중요하면 `currentTime`으로 확인해야 합니다(5-1).

### Step 4. 아무 일도 없어야 할 때

```kotlin
vm.setQuery("bx"); delay(100)
vm.setQuery("b"); delay(2_000)   // 먼저 시간을 흘려보내고
expectNoEvents()                 // 그동안 온 것이 없는지 본다
```

`expectNoEvents()`는 기다리지 않습니다. 앞의 `delay`를 빼면 나중에 올 값을 보지 못하고 통과합니다.

### Step 5. Flow 두 개를 함께 보기

```kotlin
turbineScope {
    val states = vm.uiState.testIn(backgroundScope)
    val messages = vm.messages.testIn(backgroundScope)
    states.skipItems(2)

    vm.toggleFavorite(B)

    assertEquals(Success(listOf(A, B.copy(isFavorite = true))), states.awaitItem())
    assertEquals("b 즐겨찾기 추가", messages.awaitItem())
}
```

### Step 6. 화면을 떠났다 돌아오기

```kotlin
vm.uiState.test { skipItems(2) }   // 블록이 끝나면 수집도 끝난다 = 화면을 떠남
delay(5_001)
vm.uiState.test {
    assertEquals(Success(listOf(A, B)), awaitItem())   // 옛 목록이 먼저 보이고
    assertEquals(Loading, awaitItem())                 // 다시 불러온다
    assertEquals(Success(listOf(A, B)), awaitItem())
}
```

08에서는 "5초가 넘으면 다시 요청한다"까지만 확인했습니다. 순서대로 적으니 **옛 목록 → Loading → 새 목록**이라는 화면 변화까지 드러납니다.

✅ **확인**: `./gradlew testDebugUnitTest` → 22개 통과 (Basics 7, Repository 4, ViewModel 11).

## 4. 실행 결과

앱 코드에 버그를 하나씩 넣고 두 테스트를 각각 돌린 결과입니다. 08 방식은 `f2bc2d9`의 테스트 13개, Turbine 방식은 `ab32578`의 테스트 22개입니다.

| # | 일부러 넣은 버그 | 08 방식 | Turbine |
|---|---|---|---|
| 1 | `debounce` 제거 | ✅ 잡음 | ✅ |
| 2 | `distinctUntilChanged` 제거 | ❌ 놓침 | ✅ |
| 3 | `flatMapLatest` → `flatMapMerge` | ✅ | ✅ |
| 4 | `Loading` 내보내기 제거 | ✅ | ✅ |
| 5 | `Request`를 data class로 | ✅ | ✅ |
| 6 | 실패 설정이 지워지지 않음 (08에서 실제로 있던 버그) | ✅ | ✅ |
| 7 | `WhileSubscribed(0)` | ✅ | ✅ |
| 8 | `WhileSubscribed` → `Eagerly` | ✅ | ✅ |
| 9 | 메시지 `replay = 1` | ✅ | ✅ |
| 10 | `retry` 제거 | ✅ | ✅ |
| 11 | 재시도 사이의 0.5초 대기 제거 | ❌ 놓침 | ✅ |
| 12 | 로딩 전에 `Error`가 잠깐 나옴 | ❌ 놓침 | ✅ |
| 13 | 결과 전에 빈 목록이 잠깐 나옴 | ❌ 놓침 | ✅ |
| 14 | ★를 누를 때 목록이 잠깐 비었다 참 | ❌ 놓침 | ✅ |
| 15 | 메시지를 두 번 보냄 | ✅ | ✅ |
| 16 | 14와 같지만 두 값을 쉬지 않고 연달아 보냄 | ❌ 놓침 | ✅ |
| 17 | 성공하고 1ms 뒤에 몰래 다시 요청 | ✅ | ✅ |
| 18 | 검색어를 비워도 300ms 기다림 | ✅ | ✅ (`dc02de4`에서는 ❌ 놓침) |

- **12, 13, 14, 16이 Turbine의 몫**입니다. 마지막 값은 맞으므로 `value`로는 알 수 없습니다.
- **2와 11은 도구보다 시나리오의 차이**입니다. 08에는 그 상황을 확인하는 테스트가 없었고, 08 방식으로도 쓸 수 있습니다.
- **18은 반대로 08 방식만 잡았던 버그**입니다. 08은 `passTime(1_000)`처럼 시간을 정해 두어 늦으면 실패했고, 처음 쓴 Turbine 테스트는 `awaitItem()`이 300ms를 더 기다려 줘서 통과했습니다. 시간을 확인하는 테스트를 더해 고쳤습니다.

14·16번 버그에서 나온 실제 실패 메시지입니다.
```
expected:<Success(users=[User(id=1, ...), User(id=2, name=b, isFavorite=true)])>
 but was:<Success(users=[])>
```

환경: JVM 단위 테스트(JDK는 Android Studio JBR). 앱은 08과 같아서 에뮬레이터(Android 14 automotive)에서 실행과 첫 목록 요청·응답까지만 확인했습니다.

**확인하지 못한 것**
- 기기에서 도는 계측 테스트(`androidTest`).
- Turbine 1.2.1과 coroutines 1.10 조합.

## 5. 이슈 사항 / 함정

### 5-1. 이번에 직접 확인한 것
- **`awaitItem()`은 늦은 것을 숨긴다**: 가상 시간을 필요한 만큼 넘기므로 언제 왔는지는 알 수 없습니다. 18번 버그를 이렇게 놓쳤습니다.
  ```kotlin
  val clearedAt = currentTime
  vm.setQuery("")
  assertEquals(Loading, awaitItem())
  assertEquals(0, currentTime - clearedAt)   // 이 줄이 있어야 잡힌다
  ```
- **블록이 끝난 뒤에 올 값은 보지 못한다**: 마지막 `awaitItem()` 뒤에 바로 끝나면 1ms 뒤의 값도 놓칩니다. "더는 없다"가 중요하면 `delay(2_000)` 뒤에 `expectNoEvents()`를 부릅니다.
- **값을 확인하지 않고 블록을 끝내면 실패한다**
  ```
  TurbineAssertionError: Unconsumed events found:
   - Item(2)
   - Complete
  ```
  나머지가 정말 상관없을 때만 `cancelAndIgnoreRemainingEvents()`를 씁니다. 습관처럼 쓰면 Turbine을 쓰는 이유가 없어집니다.
- **오지 않는 값을 기다리면 실제로 3초 뒤 실패한다**: `No value produced in 3s`. 이 제한은 가상 시간이 아니라 **실제 시간**이라 테스트가 3초 걸립니다.
- **버그를 넣는 실험도 틀릴 수 있다**: 처음에는 `retry(0)`으로 "재시도 제거"를 흉내 냈는데, 0은 허용되지 않는 값이라 예외가 나서 거의 모든 테스트가 실패했습니다. 잡은 것처럼 보였지만 의도한 버그가 아니어서, `retry`를 지우는 것으로 바꿔 다시 쟀습니다.

### 5-2. 알려진 함정 (이번에 재현은 안 함)

| 증상 | 원인 | 대처 |
|---|---|---|
| `Module with the Main dispatcher had failed to initialize` | `setMain`을 안 함 | `MainDispatcherRule` |
| 테스트의 시간과 ViewModel의 시간이 따로 흐름 | `TestDispatcher`를 여러 개 만들며 스케줄러를 공유하지 않음 | `testScheduler`를 넘겨 줌 |
| `StateFlow`에 `awaitComplete()`를 쓰면 실패 | hot Flow는 끝나지 않음 | 값만 확인. 블록이 끝나면 수집은 알아서 취소됨 |
| `delay`가 실제로 기다림 | 코드가 `Dispatchers.IO`를 직접 씀 | 디스패처를 생성자로 받음 |

### 5-3. 이 예제가 단순화한 부분
- 버그 넣기는 스크립트로 앱 코드를 바꿔 가며 한 일회성 실험이라 저장소에는 넣지 않았습니다. 자동으로 하는 도구로는 PIT 같은 mutation testing 도구가 있습니다.
- `fail` 인자가 이미 있어 `FakeApi.failures`와 실패시키는 방법이 둘입니다. 앞의 것은 08의 데모 버튼용입니다.

## 6. 면접 포인트
- **Q. `uiState.value`로 확인하면 안 되나?** 마지막 상태만 중요하면 충분합니다. 중간에 잘못된 상태가 잠깐 나오는 버그는 놓치므로, 순서가 중요하면 Turbine으로 봅니다.
- **Q. StandardTestDispatcher와 UnconfinedTestDispatcher는 어떻게 고르나?** 실제 순서에 가까운 Standard를 기본으로 쓰고, 값을 놓치면 안 되는 수집자에만 Unconfined를 씁니다.
- **Q. `WhileSubscribed`를 쓴 StateFlow 테스트에서 주의할 점은?** 수집자가 없으면 시작하지 않습니다. `value`만 읽으면 계속 초기값입니다.
- **Q. 테스트가 충분한지 어떻게 아나?** 통과 여부나 커버리지만으로는 알 수 없습니다. 코드를 일부러 망가뜨려 실패하는지 봅니다.

## 7. 참고
- [Android에서 Kotlin Flow 테스트](https://developer.android.com/kotlin/flow/test)
- [Android에서 코루틴 테스트](https://developer.android.com/kotlin/coroutines/test)
- [Turbine](https://github.com/cashapp/turbine)
- 이 저장소: [08-Flow](../08-Flow/README.md)
