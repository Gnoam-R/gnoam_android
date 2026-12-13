# 02. Coroutine 기초

> 스레드를 막지 않고 "일시 중단(suspend)"하는 비동기 코드입니다. 콜백 없이 순차 코드처럼 읽힙니다.

## 1. 개념

| 용어 | 뜻 |
|---|---|
| `suspend` 함수 | 중간에 멈췄다가 이어서 실행될 수 있는 함수. 멈춘 동안 **스레드를 놓아줍니다** |
| `CoroutineScope` | 코루틴의 수명 범위. 범위가 취소되면 안의 코루틴이 모두 취소됩니다 (`lifecycleScope`, `viewModelScope`) |
| `launch` / `async` | 새 코루틴을 시작합니다. `launch`는 결과 없음(`Job`), `async`는 결과 있음(`Deferred.await()`) |
| `Dispatcher` | 어느 스레드에서 돌지 정합니다. `Main`(UI), `IO`(블로킹 I/O), `Default`(CPU 연산) |
| 구조화된 동시성 | 부모는 자식이 모두 끝나야 끝납니다. 자식이 실패하면 부모와 형제도 취소됩니다 |

스레드와 비교:

| | Thread | Coroutine |
|---|---|---|
| 대기 | `Thread.sleep` → 스레드를 붙잡고 있음 | `delay` → 스레드를 놓아줌 |
| 비용 | 스레드 하나에 수백 KB 스택 | 객체 하나. 수만 개도 가능 |
| 취소 | `interrupt` (협조 어려움) | `job.cancel()` → 중단 지점에서 `CancellationException` |
| 수명 | 직접 관리 | Scope에 묶여 자동 정리 |

## 2. Setting

```kotlin
dependencies {
    implementation(libs.kotlinx.coroutines.android)      // Dispatchers.Main
    implementation(libs.androidx.lifecycle.runtime.ktx)  // lifecycleScope
    testImplementation(libs.kotlinx.coroutines.test)     // runTest
}
```

## 3. 구현 단계

화면과 분리할 수 있는 로직은 [`CoroutineSamples.kt`](app/src/main/java/com/gnoam/coroutine/CoroutineSamples.kt)에 모았습니다. Activity와 단위 테스트가 같은 코드를 씁니다.

### Step 1. `coroutineScope`: 자식이 모두 끝날 때까지 기다림
```kotlin
suspend fun doWorld(log: (String) -> Unit) = coroutineScope {
    launch { delay(2_000L); log("world2") }
    launch { delay(1_000L); log("world1") }
    log("hello")
}   // world2까지 끝나야 반환
```

### Step 2. `runBlocking`과 `lifecycleScope.launch`의 차이
```kotlin
runBlocking { CoroutineSamples.doWorld { log(it) } }        // ❌ 메인 스레드를 2초 동안 막음
lifecycleScope.launch { CoroutineSamples.doWorld { log(it) } }  // ✅ 바로 반환, 화면 안 멈춤
```
원래 예제는 `onCreate`에서 `runBlocking`을 불러 앱이 켜질 때 2초 동안 멈췄습니다. `runBlocking`은 `main()`과 테스트에서 쓰는 다리 역할이지, 앱 코드에서 쓰는 것이 아닙니다.

### Step 3. `async`/`await`로 병렬 실행
```kotlin
suspend fun sequentialSum() = fetchA() + fetchB()       // 1초 + 1초

suspend fun parallelSum() = coroutineScope {
    val a = async { fetchA() }                          // 동시에 시작
    val b = async { fetchB() }
    a.await() + b.await()                               // 1초
}
```

### Step 4. `withContext`로 스레드 바꾸기
```kotlin
lifecycleScope.launch {                      // main
    val result = withContext(Dispatchers.IO) {
        Thread.sleep(500)                    // DefaultDispatcher-worker-N
        "IO 작업 결과"
    }
    textView.text = result                   // 다시 main
}
```

### Step 5. 취소
```kotlin
tickerJob = lifecycleScope.launch {
    try {
        while (true) { log("tick"); delay(500) }   // delay가 취소 지점
    } catch (e: CancellationException) {
        throw e                                    // 삼키지 않고 다시 던짐
    } finally {
        log("finally: 자원 정리")
    }
}
tickerJob?.cancel()
```

### Step 6. 단위 테스트: 가상 시간
```kotlin
@Test fun `async 병렬 호출은 1초`() = runTest {
    assertEquals(30, CoroutineSamples.parallelSum())
    assertEquals(1_000L, currentTime)    // 실제로는 즉시 끝남
}
```

## 4. 실행 결과

Logcat 태그는 `MainActivity1004`입니다. 아래는 2026-12-13 API 34 에뮬레이터에서 직접 확인한 결과입니다.

| 버튼 | 결과 |
|---|---|
| 1. runBlocking | `hello` → `world1` → `world2` → `runBlocking finish — 메인 스레드가 2009ms 동안 멈춰 있었음` |
| 2. launch | `hello` → **`launch 직후 — 버튼 클릭 처리는 바로 끝남`** → `world1` → `world2` → `launch finish` |
| 3. async | `순차 합=30, 2003ms` / `병렬 합=30, 1003ms` |
| 4. withContext | `before: main` → `IO 작업 결과 (DefaultDispatcher-worker-1)` → `after: main` |
| 5. 취소 | `tick 1, 2, …` → cancel → `취소됨: JobCancellationException` → `finally: 자원 정리` |

단위 테스트: `./gradlew testDebugUnitTest` → `CoroutineSamplesTest` 3개 통과.

## 5. 이슈 사항 / 함정

| 증상 | 원인 | 해결 |
|---|---|---|
| 앱이 켜질 때 2초 동안 멈춤 (원래 코드) | `onCreate`에서 `runBlocking` | `lifecycleScope.launch` |
| `catch (e: Exception)`이 취소까지 삼켜서 루프가 멈추지 않음 | `CancellationException`도 `Exception`임 | 따로 잡아서 다시 던지거나 `ensureActive()` |
| `cancel()`을 했는데 계속 돎 | `while(true) { 계산 }`처럼 중단 지점이 없음. 취소는 **협조적**으로만 동작함 | `isActive` 확인, `yield()`, `delay()` |
| `GlobalScope.launch`로 띄운 작업이 화면이 사라져도 계속 돎 | 수명 범위가 앱 전체 | `lifecycleScope`, `viewModelScope` |
| 원래 폴더 이름이 `DataBinding`이었음 | 내용과 이름이 맞지 않음 | Phase 0에서 `02-Coroutine-Basics`로 바꿈 |

## 6. 면접 포인트

- **Q. suspend는 스레드를 어떻게 놓아주나요?**
  컴파일러가 suspend 함수를 **상태 기계 + `Continuation` 콜백**으로 바꿉니다(CPS 변환). 중단 지점에서 `COROUTINE_SUSPENDED`를 반환해 스레드를 돌려주고, 결과가 오면 Dispatcher가 `continuation.resume()`으로 다음 상태부터 이어서 실행합니다.
- **Q. `launch`와 `async`는 어떻게 고르나요?** 결과가 필요 없으면 `launch`, 결과가 필요하면 `async`를 씁니다. 예외 처리도 다릅니다. `launch`의 예외는 바로 부모로 전파되고, `async`는 `await()` 할 때 던집니다(단, 부모 취소는 즉시 일어납니다).
- **Q. 구조화된 동시성의 이점은?** 누수와 고아 작업이 없습니다. Scope가 취소되면 자식이 모두 정리되고, 자식이 실패하면 부모가 압니다. `SupervisorJob`을 쓰면 자식의 실패가 형제에게 번지지 않습니다.
  - 꼬리 질문: `Dispatchers.IO`와 `Default`의 차이는? `Default`는 CPU 코어 수만큼, `IO`는 최대 64개(이상)까지 스레드를 늘립니다. 둘은 스레드 풀을 공유합니다.

## 7. 참고
- [Kotlin coroutines on Android](https://developer.android.com/kotlin/coroutines)
- [Coroutines guide (kotlinlang.org)](https://kotlinlang.org/docs/coroutines-guide.html)
- [Cancellation and timeouts](https://kotlinlang.org/docs/cancellation-and-timeouts.html)
- [Testing Kotlin coroutines on Android](https://developer.android.com/kotlin/coroutines/test)
