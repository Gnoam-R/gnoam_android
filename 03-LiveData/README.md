# 03. LiveData

> 생명주기를 아는 관찰 가능한 데이터 홀더입니다. 화면이 보일 때만 값을 전달하고, 화면이 사라지면 구독을 스스로 해제합니다.

![초기 화면](docs/images/00-initial.png)

## 0. 이 예제에서 하는 작업

| 순서 | 작업 | 파일 |
|---|---|---|
| 1 | ViewBinding 켜기, livedata·테스트 의존성 추가 | `app/build.gradle.kts` |
| 2 | 빌드해서 `ActivityMainBinding` 생성 확인 | `app/build/generated/...` |
| 3 | LiveData를 가진 상태 클래스 만들기 (backing property, `map`) | `MessageStore.kt` (새 파일) |
| 4 | 버튼과 결과 TextView 배치 | `res/layout/activity_main.xml` |
| 5 | Activity에서 `observe(this)`로 구독 | `MainActivity.kt` |
| 6 | `setValue` 3번 vs `postValue` 3번 비교 | `MainActivity.kt` |
| 7 | 화면이 가려진(STOPPED) 동안 바뀐 값 확인 | `MainActivity.kt` |
| 8 | `InstantTaskExecutorRule`로 단위 테스트 | `MessageStoreTest.kt` |

```
03-LiveData/
└── app/src/
    ├── main/java/com/roh/mutablelivedata/
    │   ├── MessageStore.kt     ← MutableLiveData 를 감춘 상태 보관 클래스
    │   └── MainActivity.kt     ← observe, 버튼 처리
    ├── main/res/layout/activity_main.xml
    └── test/java/com/roh/mutablelivedata/MessageStoreTest.kt
```

## 1. 개념

- **관찰 가능(Observable)**: 값이 바뀌면 등록된 `Observer`에게 알립니다.
- **생명주기 인식**: `observe(LifecycleOwner, …)`로 등록하면 owner가 **STARTED/RESUMED**일 때만 전달하고, **DESTROYED**가 되면 스스로 해제합니다.
- **최신 값 하나**: 비활성 상태에서 값이 여러 번 바뀌어도, 다시 활성화되면 **마지막 값 하나만** 받습니다.

| | LiveData | StateFlow ([05](../05-Kotlin-Flow)) |
|---|---|---|
| 생명주기 처리 | 내장 (`observe(owner)`) | 직접 (`repeatOnLifecycle`) |
| 초기값 | 없어도 됨 | 반드시 필요 |
| 연산자 | `map`, `switchMap` 정도 | Flow 연산자 전체 |
| 플랫폼 | Android 전용 | 순수 Kotlin |

## 2. Setting

📁 `app/build.gradle.kts`
```kotlin
android {
    buildFeatures {
        viewBinding = true          // 레이아웃마다 XxxBinding 클래스 생성
    }
}
dependencies {
    implementation(libs.androidx.lifecycle.livedata.ktx)   // LiveData, MutableLiveData, map
    testImplementation(libs.androidx.arch.core.testing)    // InstantTaskExecutorRule
}
```

빌드(`./gradlew assembleDebug`)하면 `activity_main.xml`에서 바인딩 클래스가 생성됩니다. `android:id`가 snake_case(`tv_1`, `bt_post_burst`)여도 필드는 camelCase(`tv1`, `btPostBurst`)로 만들어집니다.
```
app/build/generated/data_binding_base_class_source_out/debug/out/com/roh/mutablelivedata/databinding/ActivityMainBinding.java
```
```java
public final class ActivityMainBinding implements ViewBinding {
  public final AppCompatButton bt1;
  public final AppCompatButton btPostBurst;
  public final AppCompatButton btSetBurst;
  public final TextView tv1;
  public final TextView tvLength;
  public final TextView tvLog;
  public static ActivityMainBinding inflate(@NonNull LayoutInflater inflater) { ... }
}
```

## 3. 구현 단계

### Step 1. LiveData를 가진 상태 클래스
📁 `app/src/main/java/com/roh/mutablelivedata/MessageStore.kt` (새 파일)

1. 값을 바꿀 수 있는 `MutableLiveData`는 `private`으로 숨깁니다.
2. 밖에는 읽기 전용 `LiveData`만 노출합니다(backing property 패턴).
3. 다른 LiveData에서 파생된 값은 `map`으로 만듭니다.

```kotlin
class MessageStore {
    private val _message = MutableLiveData<String>()
    val message: LiveData<String> = _message

    val length: LiveData<Int> = _message.map { it.length }

    /** 메인 스레드 전용. 즉시 바꾸고 활성 observer 에게 바로 전달 */
    fun set(text: String) { _message.value = text }

    /** 어느 스레드에서나 호출 가능. 메인으로 "예약"만 한다 */
    fun post(text: String) { _message.postValue(text) }
}
```
> 원래 예제는 Activity가 `MutableLiveData`를 직접 들고 있었습니다. 실제 앱에서는 이 역할을 ViewModel이 맡습니다 → [04](../04-ViewModel-Factory).

### Step 2. 레이아웃
📁 `app/src/main/res/layout/activity_main.xml`

원래 있던 `tv_1`, `bt_1`~`bt_3` 아래에 다음을 추가합니다: `tv_length`(파생 값), `bt_post_burst`, `bt_set_burst`, `tv_log`(observer 호출 기록).

### Step 3. 구독
📁 `app/src/main/java/com/roh/mutablelivedata/MainActivity.kt`

```kotlin
private val store = MessageStore()

override fun onCreate(savedInstanceState: Bundle?) {
    ...
    binding = ActivityMainBinding.inflate(layoutInflater)
    setContentView(binding.root)

    store.message.observe(this) {
        binding.tv1.text = it
        appendLog("observer ← $it")
    }
    store.length.observe(this) { binding.tvLength.text = "length: $it" }

    binding.bt1.setOnClickListener { store.post("onClicked button1") }
}
```

✅ **확인**: bt1을 누르면 위쪽 텍스트가 `onClicked button1`, `length: 17`로 바뀝니다.

![bt1](docs/images/01-bt1.png)

### Step 4. `setValue` 3번
📁 `MainActivity.kt`

```kotlin
binding.btSetBurst.setOnClickListener {
    binding.tvLog.text = ""
    store.set("set A"); store.set("set B"); store.set("set C")
}
```

✅ **확인**: observer가 **3번 모두** 호출됩니다.

![setValue 3번](docs/images/02-set-burst.png)

### Step 5. `postValue` 3번 (백그라운드)
📁 `MainActivity.kt`

```kotlin
binding.btPostBurst.setOnClickListener {
    binding.tvLog.text = ""
    thread {
        store.post("post A"); store.post("post B"); store.post("post C")
    }
}
```

✅ **확인**: observer는 **`post C` 한 번만** 호출됩니다. `postValue`는 메인 큐에 작업을 하나만 예약하고, 그 작업이 실행되기 전에 들어온 값은 덮어쓰기 때문입니다.

![postValue 3번](docs/images/03-post-burst.png)

### Step 6. 화면이 가려진 동안 바뀐 값
📁 `MainActivity.kt`

```kotlin
override fun onStop() {
    super.onStop()
    store.post("onStop 중에 바뀐 값")   // 지금은 observer 비활성 → 전달 안 됨
}
```

✅ **확인 방법**: 앱을 실행한 채로 다른 앱 화면을 띄워 이 화면을 가린 뒤 돌아옵니다(아래 명령은 01 예제 앱이 설치돼 있다고 가정).
```bash
adb shell am start -n com.gnoam.handler/.MainActivity
```
```bash
adb shell am start -n com.roh.mutablelivedata/.MainActivity
```
가려져 있는 동안 상태는 `STOPPED`였습니다(`dumpsys activity`로 확인). 돌아오자 observer가 `onStop 중에 바뀐 값`을 받았습니다.

![STOPPED 후 복귀](docs/images/04-after-stop.png)

### Step 7. 단위 테스트
📁 `app/src/test/java/com/roh/mutablelivedata/MessageStoreTest.kt`

JVM 테스트에는 메인 Looper가 없어 `setValue`가 실패합니다. `InstantTaskExecutorRule`이 LiveData 내부의 "메인 스레드" 실행기를 즉시 실행으로 바꿔 줍니다.
```kotlin
class MessageStoreTest {
    @get:Rule val instantTaskExecutorRule = InstantTaskExecutorRule()

    @Test fun `setValue 는 observer 에게 매번 전달된다`() {
        val store = MessageStore()
        val received = mutableListOf<String>()
        store.message.observeForever { received += it }
        store.set("A"); store.set("B")
        assertEquals(listOf("A", "B"), received)
    }

    @Test fun `map 으로 파생한 LiveData 가 같이 갱신된다`() {
        val store = MessageStore()
        val lengths = mutableListOf<Int>()
        store.length.observeForever { lengths += it }
        store.set("abc"); store.post("hello")
        assertEquals(listOf(3, 5), lengths)
    }
}
```

### Step 8. 실행
```bash
cd 03-LiveData && ./gradlew installDebug
```
```bash
cd 03-LiveData && ./gradlew testDebugUnitTest
```

## 4. 실행 결과

Logcat 태그는 `LiveDataExample`입니다. 2026-12-13 API 34 에뮬레이터에서 직접 확인했습니다.

| 동작 | 결과 |
|---|---|
| bt1 | `tv_1 = onClicked button1`, `length: 17` |
| setValue 3번 (메인) | observer ← `set A`, `set B`, `set C` (3번 모두) |
| postValue 3번 (백그라운드) | observer ← `post C` (마지막 값 하나만) |
| 다른 앱으로 가림 → 복귀 | 가려진 동안 `STOPPED`, 복귀 후 observer ← `onStop 중에 바뀐 값` |

단위 테스트: `MessageStoreTest` 2개 통과.

## 5. 이슈 사항 / 함정

| 증상 | 원인 | 해결 |
|---|---|---|
| `postValue`를 여러 번 했는데 observer는 한 번만 호출됨 (직접 확인) | `postValue`는 메인에 하나만 예약하고 값만 덮어씀 | 모든 값이 필요하면 `setValue`, 또는 Flow/Channel |
| 에뮬레이터에서 HOME을 눌러도 `onStop`이 안 불림 (직접 확인) | 이번에 쓴 차량용(Automotive) 이미지는 HOME을 눌러도 앱이 multi-window로 계속 보여서 STOPPED가 되지 않음 | 다른 Activity로 가려서 확인 (Step 6) |
| 백그라운드에서 `setValue` → `IllegalStateException: Cannot invoke setValue on a background thread` | `setValue`는 메인 전용 | `postValue`, 또는 메인으로 전환 |
| 화면 회전 후 Toast나 화면 이동 같은 "이벤트"가 다시 실행됨 | LiveData는 상태라서, 새 observer에게 마지막 값을 다시 전달함 | 이벤트에는 `SharedFlow`/`Channel` |
| Fragment에서 `observe(this)` → observer 중복 | Fragment 객체와 View의 수명이 다름 | `observe(viewLifecycleOwner)` |
| JVM 테스트에서 `setValue` 실패 | 메인 Looper가 없음 | `InstantTaskExecutorRule` |

## 6. 면접 포인트

- **Q. LiveData는 어떻게 생명주기를 아나요?**
  `observe(owner, observer)`는 observer를 `LifecycleBoundObserver`로 감싸 owner의 `Lifecycle`에 등록합니다. 상태가 STARTED 이상일 때만 active로 보고 값을 전달하고, DESTROYED가 되면 해제합니다. 값마다 version을 두어, 다시 활성화될 때 놓친 최신 값 하나만 보냅니다.
- **Q. `setValue`와 `postValue`의 차이는?** `setValue`는 메인에서 동기로 즉시 전달합니다. `postValue`는 아무 스레드에서나 부를 수 있지만 메인에 Runnable 하나를 예약할 뿐이라, 실행 전에 들어온 값은 덮어써집니다(Step 5).
- **Q. 요즘도 LiveData를 쓰나요?** 기존 코드와 Java 코드에서는 씁니다. 새 코드에서는 StateFlow + `repeatOnLifecycle`(또는 Compose의 `collectAsStateWithLifecycle`)을 더 많이 씁니다.

## 7. 참고
- [LiveData overview](https://developer.android.com/topic/libraries/architecture/livedata)
- [View binding](https://developer.android.com/topic/libraries/view-binding)
- [Lifecycle-aware components](https://developer.android.com/topic/libraries/architecture/lifecycle)
- [InstantTaskExecutorRule](https://developer.android.com/reference/androidx/arch/core/executor/testing/InstantTaskExecutorRule)
