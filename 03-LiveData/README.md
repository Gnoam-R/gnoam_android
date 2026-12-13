# 03. LiveData

> 생명주기를 아는 관찰 가능한 데이터 홀더입니다. 화면이 보일 때만 값을 전달하고, 화면이 사라지면 구독을 스스로 해제합니다.

## 1. 개념

- **관찰 가능(Observable)**: 값이 바뀌면 등록된 `Observer`에게 알립니다.
- **생명주기 인식**: `observe(LifecycleOwner, …)`로 등록하면 owner가 **STARTED/RESUMED**일 때만 전달하고, **DESTROYED**가 되면 자동으로 해제합니다.
- **최신 값 하나**: 비활성 상태에서 값이 여러 번 바뀌어도, 다시 활성화되면 **마지막 값 하나만** 받습니다.

| | LiveData | StateFlow ([05](../05-Kotlin-Flow), 08 예정) |
|---|---|---|
| 생명주기 처리 | 내장 (`observe(owner)`) | 직접 (`repeatOnLifecycle`) |
| 초기값 | 없어도 됨 | 반드시 필요 |
| 연산자 | `map`, `switchMap` 정도 | Flow 연산자 전체 |
| 플랫폼 | Android 전용 | 순수 Kotlin (도메인·테스트에서 쓰기 쉬움) |

## 2. Setting

```kotlin
android { buildFeatures { viewBinding = true } }

dependencies {
    implementation(libs.androidx.lifecycle.livedata.ktx)     // LiveData, map
    testImplementation(libs.androidx.arch.core.testing)      // InstantTaskExecutorRule
}
```

## 3. 구현 단계

### Step 1. backing property로 쓰기 권한 숨기기 ([`MessageStore.kt`](app/src/main/java/com/roh/mutablelivedata/MessageStore.kt))
```kotlin
class MessageStore {
    private val _message = MutableLiveData<String>()
    val message: LiveData<String> = _message            // 밖에서는 읽기만

    val length: LiveData<Int> = _message.map { it.length }   // 파생 LiveData

    fun set(text: String) { _message.value = text }      // 메인 스레드 전용, 즉시
    fun post(text: String) { _message.postValue(text) }  // 아무 스레드, 메인으로 예약
}
```
원래 예제는 Activity가 `MutableLiveData`를 직접 들고 있었습니다. 실제 앱에서는 이 역할을 ViewModel이 맡습니다 → [04](../04-ViewModel-Factory).

### Step 2. 관찰
```kotlin
store.message.observe(this) { binding.tv1.text = it }
store.length.observe(this) { binding.tvLength.text = "length: $it" }
```

### Step 3. `setValue`와 `postValue`의 차이 확인
```kotlin
binding.btSetBurst.setOnClickListener {     // 메인
    store.set("set A"); store.set("set B"); store.set("set C")
}
binding.btPostBurst.setOnClickListener {
    thread { store.post("post A"); store.post("post B"); store.post("post C") }
}
```

### Step 4. 비활성일 때 바뀐 값
```kotlin
override fun onStop() {
    super.onStop()
    store.post("onStop 중에 바뀐 값")   // 지금은 observer가 비활성이라 전달 안 됨 → 다시 STARTED가 되면 전달
}
```

### Step 5. 단위 테스트
```kotlin
@get:Rule val instantTaskExecutorRule = InstantTaskExecutorRule()  // "메인 스레드" 실행기를 즉시 실행으로

@Test fun `map 으로 파생한 LiveData 가 같이 갱신된다`() {
    val lengths = mutableListOf<Int>()
    store.length.observeForever { lengths += it }
    store.set("abc"); store.post("hello")
    assertEquals(listOf(3, 5), lengths)
}
```

## 4. 실행 결과

Logcat 태그는 `LiveDataExample`입니다. 아래는 2026-12-13 API 34 에뮬레이터에서 직접 확인한 결과입니다.

| 동작 | 결과 |
|---|---|
| bt1 | `tv_1 = onClicked button1`, `length: 17` |
| setValue 3번 (메인) | observer ← `set A`, `set B`, `set C` (**3번 모두** 전달) |
| postValue 3번 (백그라운드) | observer ← `post C` (**마지막 값 하나만**) |
| 다른 앱 화면으로 가림 → 복귀 | 가려진 동안 상태 `STOPPED`를 확인. 복귀하자 observer ← `onStop 중에 바뀐 값` |

단위 테스트: `MessageStoreTest` 2개 통과.

## 5. 이슈 사항 / 함정

| 증상 | 원인 | 해결 |
|---|---|---|
| 백그라운드 스레드에서 `setValue` → `IllegalStateException: Cannot invoke setValue on a background thread` | `setValue`는 메인 전용 | `postValue`, 또는 메인으로 전환 |
| `postValue`를 여러 번 했는데 observer는 한 번만 호출됨 | `postValue`는 메인 큐에 **하나만** 예약하고 그 사이에는 값만 덮어씀 (위 실행 결과로 확인) | 모든 값이 필요하면 `setValue`를 쓰거나 Flow/Channel을 씀 |
| 화면 회전 후 `Toast`/화면 이동 같은 "이벤트"가 다시 실행됨 | LiveData는 상태라서, 새 observer가 붙으면 마지막 값을 다시 전달함 | 이벤트에는 `SharedFlow`/`Channel`을 쓰거나 이벤트를 소비하는 방식으로 처리 |
| Fragment에서 `observe(this)` → observer 중복 | Fragment 객체와 View의 수명이 다름 | `observe(viewLifecycleOwner)` |
| 에뮬레이터에서 HOME을 눌러도 `onStop`이 안 불림 | 이번에 쓴 Automotive 이미지는 앱이 multi-window로 계속 보여서 STOPPED가 되지 않음 (직접 확인) | 다른 Activity로 가려서 확인 |
| JVM 테스트에서 `setValue`가 실패 | 메인 Looper가 없음 | `InstantTaskExecutorRule` |

## 6. 면접 포인트

- **Q. LiveData는 어떻게 생명주기를 아나요?**
  `observe(owner, observer)`는 observer를 `LifecycleBoundObserver`로 감싸서 owner의 `Lifecycle`에 등록합니다. 상태가 STARTED 이상일 때만 active로 보고 값을 전달하고, DESTROYED가 되면 `removeObserver`합니다. 값마다 version을 두어, 다시 활성화될 때 놓친 최신 값 하나만 전달합니다.
- **Q. `setValue`와 `postValue`의 차이는?** `setValue`는 메인에서 동기로 즉시 전달합니다. `postValue`는 아무 스레드에서나 부를 수 있지만 메인에 Runnable을 하나 예약할 뿐이라, 실행 전에 들어온 값은 덮어써집니다.
- **Q. 요즘도 LiveData를 쓰나요?** 기존 코드와 Java 코드에서는 여전히 씁니다. 새 코드에서는 연산자와 테스트, 멀티플랫폼 때문에 StateFlow + `repeatOnLifecycle`(또는 Compose의 `collectAsStateWithLifecycle`)을 더 많이 씁니다.

## 7. 참고
- [LiveData overview](https://developer.android.com/topic/libraries/architecture/livedata)
- [Lifecycle-aware components](https://developer.android.com/topic/libraries/architecture/lifecycle)
- [InstantTaskExecutorRule](https://developer.android.com/reference/androidx/arch/core/executor/testing/InstantTaskExecutorRule)
