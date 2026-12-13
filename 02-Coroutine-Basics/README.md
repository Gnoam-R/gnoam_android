# 02. Coroutine 기초

> 스레드를 막지 않고 "일시 중단(suspend)"하는 비동기 코드입니다. 콜백 없이 순차 코드처럼 읽힙니다.

![초기 화면](docs/images/00-initial.png)

## 0. 이 예제에서 하는 작업

| 순서 | 작업 | 파일 |
|---|---|---|
| 1 | 코루틴·lifecycle·테스트 의존성 추가 | `app/build.gradle.kts` |
| 2 | 화면과 무관한 코루틴 로직을 별도 객체로 분리 | `CoroutineSamples.kt` (새 파일) |
| 3 | 버튼 6개와 로그 TextView 배치 | `res/layout/activity_main.xml` |
| 4 | `runBlocking`과 `lifecycleScope.launch` 비교 | `MainActivity.kt` |
| 5 | `async`/`await`로 순차 vs 병렬 시간 재기 | `MainActivity.kt` |
| 6 | `withContext(Dispatchers.IO)`로 스레드 전환 | `MainActivity.kt` |
| 7 | 취소 가능한 반복 작업과 `job.cancel()` | `MainActivity.kt` |
| 8 | `runTest` 가상 시간으로 단위 테스트 | `CoroutineSamplesTest.kt` |
| 9 | 에뮬레이터 실행, 테스트 실행 | — |

```
02-Coroutine-Basics/
└── app/src/
    ├── main/java/com/gnoam/coroutine/
    │   ├── CoroutineSamples.kt     ← 순수 코루틴 로직 (Activity·테스트 공용)
    │   └── MainActivity.kt         ← 버튼 → 예제 실행, 로그 출력
    ├── main/res/layout/activity_main.xml
    └── test/java/com/gnoam/coroutine/CoroutineSamplesTest.kt
```

## 1. 개념

| 용어 | 뜻 |
|---|---|
| `suspend` 함수 | 중간에 멈췄다가 이어서 실행될 수 있는 함수. 멈춘 동안 **스레드를 놓아줍니다** |
| `CoroutineScope` | 코루틴의 수명 범위. 범위가 취소되면 안의 코루틴도 모두 취소됩니다 (`lifecycleScope`, `viewModelScope`) |
| `launch` / `async` | 새 코루틴 시작. `launch`는 결과 없음(`Job`), `async`는 결과 있음(`Deferred.await()`) |
| `Dispatcher` | 실행 스레드. `Main`(UI), `IO`(블로킹 I/O), `Default`(CPU 연산) |
| 구조화된 동시성 | 부모는 자식이 모두 끝나야 끝나고, 자식이 실패하면 부모와 형제도 취소됩니다 |

| | Thread | Coroutine |
|---|---|---|
| 대기 | `Thread.sleep` → 스레드를 붙잡음 | `delay` → 스레드를 놓아줌 |
| 비용 | 스레드 하나에 수백 KB 스택 | 객체 하나. 수만 개도 가능 |
| 취소 | `interrupt` (협조 어려움) | `job.cancel()` → 중단 지점에서 `CancellationException` |
| 수명 | 직접 관리 | Scope에 묶여 자동 정리 |

## 2. Setting

📁 `app/build.gradle.kts`
```kotlin
dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)      // Dispatchers.Main (안드로이드 메인 Looper)
    implementation(libs.androidx.lifecycle.runtime.ktx)  // lifecycleScope
    testImplementation(libs.kotlinx.coroutines.test)     // runTest, currentTime
}
```
버전은 모든 예제가 함께 쓰는 `gradle/libs.versions.toml`에 있습니다(coroutines 1.9.0, lifecycle 2.8.7).

## 3. 구현 단계

### Step 1. 코루틴 로직을 따로 빼기
📁 `app/src/main/java/com/gnoam/coroutine/CoroutineSamples.kt` (새 파일)

Activity 안에 두면 테스트할 수 없으므로 `object`로 분리합니다. 로그는 함수 인자(`log: (String) -> Unit`)로 받아 화면과 테스트 양쪽에서 씁니다.

```kotlin
object CoroutineSamples {
    // coroutineScope: 안에서 launch 한 자식이 "모두" 끝나야 반환된다
    suspend fun doWorld(log: (String) -> Unit) = coroutineScope {
        launch { delay(2_000L); log("world2") }
        launch { delay(1_000L); log("world1") }
        log("hello")
    }

    suspend fun fetchA(): Int { delay(1_000L); return 10 }   // 네트워크 호출 흉내
    suspend fun fetchB(): Int { delay(1_000L); return 20 }

    suspend fun sequentialSum(): Int = fetchA() + fetchB()   // 약 2초

    suspend fun parallelSum(): Int = coroutineScope {        // 약 1초
        val a = async { fetchA() }
        val b = async { fetchB() }
        a.await() + b.await()
    }
}
```

### Step 2. 레이아웃
📁 `app/src/main/res/layout/activity_main.xml`

`ScrollView` 안에 버튼 6개(`bt_run_blocking`, `bt_launch`, `bt_async`, `bt_with_context`, `bt_start_ticker`, `bt_cancel_ticker`)와 로그용 `tv_log`를 둡니다.

### Step 3. `runBlocking`과 `lifecycleScope.launch` 비교
📁 `app/src/main/java/com/gnoam/coroutine/MainActivity.kt`

```kotlin
private fun runBlockingDemo() {
    val start = SystemClock.elapsedRealtime()
    runBlocking { CoroutineSamples.doWorld { log(it) } }      // ❌ 메인 스레드가 2초 멈춤
    log("runBlocking finish — 메인 스레드가 ${SystemClock.elapsedRealtime() - start}ms 동안 멈춰 있었음")
}

private fun launchDemo() {
    lifecycleScope.launch {                                    // ✅ 바로 반환
        CoroutineSamples.doWorld { log(it) }
        log("launch finish (onDestroy 되면 자동 취소)")
    }
    log("launch 직후 — 버튼 클릭 처리는 바로 끝남")
}
```

✅ **확인 (runBlocking)**: 누르는 순간 화면이 2초 멈춘 뒤 로그 4줄이 **한꺼번에** 나타납니다. 메인이 막혀 있는 동안에는 그리지 못하기 때문입니다.

![runBlocking](docs/images/01-run-blocking.png)

✅ **확인 (launch)**: `hello` 바로 다음에 `launch 직후` 로그가 찍힙니다. 클릭 처리는 즉시 끝나고, `world1`과 `world2`는 각각 1초, 2초 뒤에 나타납니다.

![launch](docs/images/02-launch.png)

> 원래 예제는 `onCreate`에서 `runBlocking`을 불러 앱이 켜질 때 2초 동안 멈췄습니다. `runBlocking`은 `main()`과 테스트에서 쓰는 다리 역할이고, 앱 코드에는 쓰지 않습니다.

### Step 4. `async`로 병렬 실행
📁 `MainActivity.kt`

```kotlin
private fun asyncDemo() {
    lifecycleScope.launch {
        var start = SystemClock.elapsedRealtime()
        val seq = CoroutineSamples.sequentialSum()
        log("순차 합=$seq, ${SystemClock.elapsedRealtime() - start}ms")

        start = SystemClock.elapsedRealtime()
        val par = CoroutineSamples.parallelSum()
        log("병렬 합=$par, ${SystemClock.elapsedRealtime() - start}ms")
    }
}
```

### Step 5. `withContext`로 스레드 바꾸기
📁 `MainActivity.kt`

```kotlin
private fun withContextDemo() {
    lifecycleScope.launch {
        log("before: ${Thread.currentThread().name}")              // main
        val result = withContext(Dispatchers.IO) {
            Thread.sleep(500)                                       // 블로킹 I/O 흉내
            "IO 작업 결과 (${Thread.currentThread().name})"         // DefaultDispatcher-worker-N
        }
        log(result)
        log("after: ${Thread.currentThread().name}")               // 다시 main
    }
}
```

✅ **확인 (Step 4 + 5)**: 순차 약 2000ms, 병렬 약 1000ms가 나옵니다. IO 블록 안에서만 스레드 이름이 `DefaultDispatcher-worker-1`로 바뀝니다.

![async와 withContext](docs/images/03-async-withcontext.png)

### Step 6. 취소
📁 `MainActivity.kt`

1. `Job`을 필드에 저장합니다. 이미 돌고 있으면 새로 시작하지 않습니다.
2. 반복문 안의 `delay`가 **취소 지점**입니다. `cancel()`이 불리면 여기서 `CancellationException`이 납니다.
3. `CancellationException`은 **삼키지 말고 다시 던집니다**. 정리 코드는 `finally`에 둡니다.

```kotlin
private var tickerJob: Job? = null

private fun startTicker() {
    if (tickerJob?.isActive == true) return
    tickerJob = lifecycleScope.launch {
        try {
            var count = 0
            while (true) {
                log("tick ${++count}")
                delay(500)
            }
        } catch (e: CancellationException) {
            log("취소됨: ${e.javaClass.simpleName}")
            throw e
        } finally {
            log("finally: 자원 정리")
        }
    }
}

private fun cancelTicker() { tickerJob?.cancel() }
```

✅ **확인**: `tick 1, 2, …` → cancel 버튼 → `취소됨: JobCancellationException` → `finally: 자원 정리`.

### Step 7. 단위 테스트
📁 `app/src/test/java/com/gnoam/coroutine/CoroutineSamplesTest.kt`

`runTest`는 `delay`를 **가상 시간**으로 건너뜁니다. 2초짜리 코드도 바로 끝나고, `currentTime`으로 "몇 초가 흘렀어야 하는지"를 검사할 수 있습니다.

```kotlin
@Test
fun `coroutineScope 는 자식이 모두 끝난 뒤 반환된다`() = runTest {
    val logs = mutableListOf<String>()
    CoroutineSamples.doWorld { logs += it }
    logs += "finish"
    assertEquals(listOf("hello", "world1", "world2", "finish"), logs)
    assertEquals(2_000L, currentTime)
}

@Test fun `순차 호출은 1초 + 1초`() = runTest {
    assertEquals(30, CoroutineSamples.sequentialSum()); assertEquals(2_000L, currentTime)
}

@Test fun `async 병렬 호출은 1초`() = runTest {
    assertEquals(30, CoroutineSamples.parallelSum()); assertEquals(1_000L, currentTime)
}
```

### Step 8. 실행
```bash
cd 02-Coroutine-Basics && ./gradlew installDebug
```
```bash
cd 02-Coroutine-Basics && ./gradlew testDebugUnitTest
```

## 4. 실행 결과

Logcat 태그는 `MainActivity1004`입니다. 2026-12-13 API 34 에뮬레이터에서 직접 확인했습니다.

| 버튼 | 결과 |
|---|---|
| 1. runBlocking | `hello` → `world1` → `world2` → `runBlocking finish — 메인 스레드가 2009ms 동안 멈춰 있었음` |
| 2. launch | `hello` → **`launch 직후 — 버튼 클릭 처리는 바로 끝남`** → `world1` → `world2` → `launch finish` |
| 3. async | `순차 합=30, 2003ms` / `병렬 합=30, 1003ms` |
| 4. withContext | `before: main` → `IO 작업 결과 (DefaultDispatcher-worker-1)` → `after: main` |
| 5. 취소 | `tick 1, 2, …` → cancel → `취소됨: JobCancellationException` → `finally: 자원 정리` |

단위 테스트: `CoroutineSamplesTest` 3개 통과.

## 5. 이슈 사항 / 함정

| 증상 | 원인 | 해결 |
|---|---|---|
| 앱이 켜질 때 2초 동안 멈춤 (원래 코드, 직접 재현) | `onCreate`에서 `runBlocking` | `lifecycleScope.launch` |
| `catch (e: Exception)`이 취소까지 삼켜 루프가 멈추지 않음 | `CancellationException`도 `Exception`임 | 따로 잡아서 다시 던지거나 `ensureActive()` |
| `cancel()`을 했는데 계속 돎 | `while(true) { 계산 }`처럼 중단 지점이 없음. 취소는 **협조적**으로만 동작함 | `isActive` 확인, `yield()`, `delay()` |
| `GlobalScope.launch`로 띄운 작업이 화면이 사라져도 계속 돎 | 수명 범위가 앱 전체 | `lifecycleScope`, `viewModelScope` |
| 원래 폴더 이름이 `DataBinding` | 내용(Coroutine)과 이름이 맞지 않음 | Phase 0에서 이름 변경 |

첫 줄은 직접 재현했습니다. 나머지는 문서화된 동작으로, 이 예제에서 따로 재현하지는 않았습니다.

## 6. 면접 포인트

- **Q. suspend는 스레드를 어떻게 놓아주나요?**
  컴파일러가 suspend 함수를 **상태 기계 + `Continuation`**으로 바꿉니다(CPS 변환). 중단 지점에서 `COROUTINE_SUSPENDED`를 반환해 스레드를 돌려주고, 결과가 오면 Dispatcher가 `resume()`으로 다음 상태부터 이어서 실행합니다.
- **Q. `launch`와 `async`는 어떻게 고르나요?** 결과가 필요 없으면 `launch`, 결과가 필요하면 `async`를 씁니다. `launch`의 예외는 바로 부모로 전파되고, `async`는 `await()` 할 때 다시 던집니다(부모 취소는 즉시 일어납니다).
- **Q. 구조화된 동시성의 이점은?** 누수와 고아 작업이 없습니다. `SupervisorJob`을 쓰면 자식의 실패가 형제에게 번지지 않습니다.
  - 꼬리 질문: `IO`와 `Default`의 차이는? `Default`는 CPU 코어 수만큼, `IO`는 최대 64개(이상)까지 스레드를 늘립니다. 둘은 스레드 풀을 공유합니다.

## 7. 참고
- [Kotlin coroutines on Android](https://developer.android.com/kotlin/coroutines)
- [Coroutines guide (kotlinlang.org)](https://kotlinlang.org/docs/coroutines-guide.html)
- [Cancellation and timeouts](https://kotlinlang.org/docs/cancellation-and-timeouts.html)
- [Testing Kotlin coroutines on Android](https://developer.android.com/kotlin/coroutines/test)
