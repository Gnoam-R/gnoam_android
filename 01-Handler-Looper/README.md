# 01. Handler · Looper · MessageQueue

> 안드로이드 스레드 통신의 기본 구조입니다. 백그라운드에서 일하고, 결과는 메인(UI) 스레드에 "메시지"로 넘깁니다.

![초기 화면](docs/images/01-initial.png)

## 0. 이 예제에서 하는 작업

| 순서 | 작업 | 파일 |
|---|---|---|
| 1 | 화면에 버튼 4개와 로그 TextView 배치 | `app/src/main/res/layout/activity_main.xml` |
| 2 | 메인 Looper에 연결된 Handler 만들기 → `post(Runnable)` | `MainActivity.kt` |
| 3 | `HandlerThread` 만들고 `start()` → 백그라운드 Handler | `MainActivity.kt` |
| 4 | 백그라운드 결과를 메인 Handler로 넘기기 | `MainActivity.kt` |
| 5 | (실패 예제) 백그라운드에서 View를 직접 바꿔 보기 | `MainActivity.kt` |
| 6 | `handleMessage`를 오버라이드한 Handler + `obtainMessage` + 지연 전송 | `MainActivity.kt` |
| 7 | `onDestroy`에서 큐 비우기, Looper 종료 | `MainActivity.kt` |
| 8 | 에뮬레이터에서 버튼별 로그 확인 | — |

```
01-Handler-Looper/
└── app/src/main/
    ├── AndroidManifest.xml
    ├── java/com/gnoam/handler/MainActivity.kt   ← 예제 코드 전부
    └── res/layout/activity_main.xml
```

## 1. 개념

| 구성 요소 | 개수 | 역할 |
|---|---|---|
| **Looper** | 스레드당 최대 1개 | `MessageQueue`에서 메시지를 하나씩 꺼내 처리하는 무한 루프. 메인 스레드는 앱이 시작될 때 이미 갖고 있습니다 |
| **MessageQueue** | Looper당 1개 | 처리할 `Message`/`Runnable`이 실행 시각 순서로 쌓이는 큐 |
| **Handler** | 여러 개 가능 | 특정 Looper의 큐에 작업을 넣고(`post`, `sendMessage`), **그 Looper의 스레드에서** 처리합니다 |
| **HandlerThread** | — | Looper를 가진 `Thread`. `start()`를 호출한 뒤에야 `looper`를 쓸 수 있습니다 |

```
[myThread]                       [main]
workerHandler.post { 작업 }      Looper.loop()
   └─ mainHandler.post { UI } ──▶ MessageQueue ──▶ Runnable 실행 (tvMain.text = …)
```

UI는 **View 계층을 만든 스레드(메인)** 에서만 바꿀 수 있습니다. 그래서 백그라운드 결과는 메인 Looper에 연결된 Handler로 넘깁니다.

| 비교 | 특징 |
|---|---|
| Handler/Looper | 가장 아래 계층입니다. Activity 생명주기 콜백과 Choreographer도 메인 Looper에서 돌아갑니다 |
| `View.post`, `runOnUiThread` | 내부적으로 메인 Handler에 post합니다 |
| Coroutine `Dispatchers.Main` | 안드로이드에서는 결국 메인 Looper의 Handler를 씁니다 → [02](../02-Coroutine-Basics) |

## 2. Setting

추가 의존성은 없습니다. 프레임워크의 `android.os.Handler`, `Looper`, `HandlerThread`, `Message`만 씁니다.

`app/build.gradle.kts`에는 공통 의존성만 있습니다.
```kotlin
dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
}
```

## 3. 구현 단계

### Step 1. 레이아웃 만들기
📁 `app/src/main/res/layout/activity_main.xml`

결과를 보여줄 `tv_main`, 버튼 4개, 로그를 쌓을 `tv_log`를 세로로 배치합니다.
```xml
<LinearLayout android:orientation="vertical" android:padding="24dp" ...>
    <!-- ⚠ tv_main 을 wrap_content 로 둔 이유는 Step 5 에서 설명 -->
    <TextView android:id="@+id/tv_main"
        android:layout_width="wrap_content"
        android:layout_gravity="center_horizontal" ... />
    <Button android:id="@+id/bt_post"          android:text="1. post(Runnable) → 메인 Looper" />
    <Button android:id="@+id/bt_handler_thread" android:text="2. HandlerThread 작업 → 메인으로 결과 전달" />
    <Button android:id="@+id/bt_wrong_thread"   android:text="2-1. 백그라운드에서 직접 UI 변경 (실패)" />
    <Button android:id="@+id/bt_message"        android:text="3. Message(what, obj) + 지연 전송" />
    <TextView android:id="@+id/tv_log" ... />
</LinearLayout>
```

### Step 2. 메인 Handler로 `post`하기
📁 `app/src/main/java/com/gnoam/handler/MainActivity.kt`

1. 메인 Looper에 연결된 Handler를 필드로 만듭니다.
2. 버튼을 누르면 Runnable을 post하고, post **전과 후**에 로그를 찍습니다.

```kotlin
private val mainHandler = Handler(Looper.getMainLooper())

private fun testPost() {
    log("post 전 (thread=${threadName()})")
    mainHandler.post {
        tvMain.text = "use handler"
        log("post 된 Runnable 실행 (thread=${threadName()})")
    }
    log("post 후 — Runnable 은 아직 실행 전")
}
```

✅ **확인**: `post 후` 로그가 `Runnable 실행`보다 **먼저** 찍힙니다. post는 큐에 넣고 바로 반환하고, Runnable은 지금 처리 중인 클릭 이벤트가 끝난 다음에 실행되기 때문입니다.

![post](docs/images/02-post.png)

### Step 3. HandlerThread 만들기
📁 `MainActivity.kt`

1. `HandlerThread`를 만들고 **반드시 `start()`** 를 호출합니다. `start()` 전에는 `looper`가 null입니다(원래 코드의 버그).
2. 그 Looper로 백그라운드 Handler를 만듭니다.

```kotlin
private val workerThread = HandlerThread("myThread").apply { start() }
private val workerHandler = Handler(workerThread.looper)
```

### Step 4. 백그라운드에서 일하고 결과는 메인으로
📁 `MainActivity.kt`

```kotlin
private fun testHandlerThread() {
    workerHandler.post {                       // myThread에서 실행
        log("작업 시작 (thread=${threadName()})")
        Thread.sleep(1_000)                    // 무거운 작업 흉내
        val result = "worker 결과"
        mainHandler.post {                     // main에서 실행
            tvMain.text = result
            log("UI 반영 (thread=${threadName()})")
        }
    }
}
```
로그 함수도 어느 스레드에서 불릴지 모르므로, 메인이 아니면 메인으로 넘겨서 씁니다.
```kotlin
private fun log(text: String) {
    Log.d(TAG, text)
    if (Looper.myLooper() == Looper.getMainLooper()) appendLog(text) else mainHandler.post { appendLog(text) }
}
```

✅ **확인**: `작업 시작 (thread=myThread)` → 약 1초 뒤 `UI 반영 (thread=main)`, 화면 제목이 `worker 결과`로 바뀝니다.

![HandlerThread](docs/images/03-handler-thread.png)

### Step 5. (실패 예제) 백그라운드에서 View를 직접 바꾸기
📁 `MainActivity.kt`

```kotlin
private fun testWrongThread() {
    workerHandler.post {
        try {
            tvMain.text = "백그라운드에서 변경 시도 ${System.currentTimeMillis()}"
        } catch (e: RuntimeException) {
            log("${e.javaClass.simpleName}: ${e.message}")
        }
    }
}
```

✅ **확인**: 화면 아래 View 트리의 `tv_log`에는 다음 내용이 들어갑니다(uiautomator로 읽은 값).
```
CalledFromWrongThreadException: Only the original thread that created a view hierarchy can touch its views. Expected: main Calling: myThread
```

⚠ **그런데 화면은 이상해집니다.** 아래는 버튼을 누른 직후의 실제 화면입니다.
- 제목은 새 글자가 들어갔지만 크기가 다시 계산되지 않아 `백그라운드`까지만 보입니다.
- 예외 로그는 텍스트로는 들어가 있는데 화면에는 그려지지 않았습니다.

![wrong thread 직후](docs/images/04-wrong-thread.png)

메인 스레드에서 다른 버튼(1번)을 눌러 화면을 갱신해도 `tv_log`의 높이가 늘어나지 않습니다. 그래서 4줄 중 한 줄만 보입니다.

![wrong thread 이후](docs/images/04b-wrong-thread-after.png)

**왜 이렇게 되나요?** 스레드 검사는 `setText` → `requestLayout()` → `ViewRootImpl.checkThread()` 경로에서 일어납니다. 예외가 이 경로 **중간에서** 터지면, 일부 View에는 "레이아웃 다시 해 줘" 플래그가 켜진 채로 남습니다. 그 뒤로는 "이미 요청돼 있다"고 판단해 부모까지 요청이 올라가지 않고, 그래서 레이아웃이 멈춥니다. **예외를 catch해도 화면은 망가집니다.**

> 처음에는 `tv_main`을 `match_parent`로 만들어서 예외가 아예 나지 않았습니다. 너비가 고정이면 글자가 바뀌어도 크기가 그대로라 `requestLayout()`이 불리지 않고, 그래서 검사도 일어나지 않습니다. 그렇다고 안전한 것은 아닙니다. 예외를 확실히 보여주려고 `wrap_content`로 바꿨습니다.

### Step 6. Message로 데이터 넘기기
📁 `MainActivity.kt`

1. `handleMessage`를 오버라이드한 Handler를 만듭니다. `what`으로 메시지 종류를 구분합니다.
2. `obtainMessage(what, obj)`로 **재사용 풀에서** 메시지를 꺼냅니다. `Message()`로 새로 만들지 않습니다.
3. `sendMessageDelayed`로 0.5초 뒤에 처리되게 보냅니다.

```kotlin
data class User(val id: String, val name: String)

private val messageHandler = object : Handler(Looper.getMainLooper()) {
    override fun handleMessage(msg: Message) {
        when (msg.what) {
            MSG_USER -> {
                val user = msg.obj as User
                tvMain.text = "Message: ${user.name}"
            }
        }
    }
}

private fun testMessage() {
    val message = messageHandler.obtainMessage(MSG_USER, User("1", "roh"))
    messageHandler.sendMessageDelayed(message, 500)
}
```

✅ **확인**: `sendMessageDelayed 후 — 바로 반환` → 0.5초 뒤 `handleMessage what=MSG_USER obj=User(id=1, name=roh) (thread=main)`, 제목이 `Message: roh`로 바뀝니다.

![Message](docs/images/05-message.png)

### Step 7. 정리
📁 `MainActivity.kt`

```kotlin
override fun onDestroy() {
    mainHandler.removeCallbacksAndMessages(null)    // 남은 작업이 Activity를 붙잡지 않게
    messageHandler.removeCallbacksAndMessages(null)
    workerThread.quitSafely()                       // Looper 종료 → 스레드 종료
    super.onDestroy()
}
```

### Step 8. 실행
```bash
cd 01-Handler-Looper && ./gradlew installDebug
```
Logcat에서 `HandlerExample` 태그로 필터링하면 화면 로그와 같은 내용을 볼 수 있습니다.

## 4. 실행 결과

2026-12-13 API 34 에뮬레이터에서 직접 확인했습니다(스크린샷은 위 단계별 이미지).

| 버튼 | 결과 |
|---|---|
| 1. post | `post 전 (main)` → `post 후 — Runnable 은 아직 실행 전` → `post 된 Runnable 실행 (main)` |
| 2. HandlerThread | `작업 시작 (thread=myThread)` → 1초 뒤 `UI 반영 (thread=main)` |
| 2-1. 백그라운드에서 UI 변경 | `CalledFromWrongThreadException …` (View 트리에는 들어가지만, 그 뒤 레이아웃이 멈춤) |
| 3. Message | `sendMessageDelayed 후 — 바로 반환` → 0.5초 뒤 `handleMessage what=MSG_USER obj=User(id=1, name=roh) (thread=main)` |

## 5. 이슈 사항 / 함정

| 증상 | 원인 | 해결 |
|---|---|---|
| `Handler(eThread.looper)`에서 NPE 또는 IllegalArgumentException | `HandlerThread.start()` 전이라 `looper`가 null (원래 코드의 버그) | `start()` 먼저 |
| 백그라운드에서 `setText`를 해도 예외가 안 날 때가 있음 | 검사는 `requestLayout()` 경로에서만 일어남. 크기가 고정된 View는 그 경로를 타지 않음(직접 확인) | 예외가 안 나도 잘못된 코드. 항상 메인으로 넘김 |
| 예외를 catch했는데 화면 갱신이 멈춤 | `requestLayout` 도중 예외 → 레이아웃 요청 플래그가 켜진 채 남음(직접 확인, Step 5 스크린샷) | catch로 해결할 문제가 아님. 처음부터 메인에서 바꿈 |
| Activity 메모리 누수 | 지연 메시지나 Runnable이 큐에 남아 Activity(익명 Handler 서브클래스)를 참조 | `removeCallbacksAndMessages(null)`, 또는 정적 클래스 + 약한 참조 |
| 원래 파일에 `<<<<<<< Updated upstream`이 들어 있어 빌드 실패 | git stash 충돌을 정리하지 않고 커밋 | Phase 0에서 정리 |

## 6. 면접 포인트

- **Q. Looper, Handler, MessageQueue의 관계는?**
  스레드 하나에 Looper 하나와 큐 하나가 있고, Handler는 여러 개일 수 있습니다. `handleMessage`는 Handler를 만든 스레드가 아니라 **Handler가 연결된 Looper의 스레드**에서 실행됩니다.
  - 꼬리 질문: 메인 스레드의 무한 루프는 왜 ANR이 아닌가요? 큐가 비면 `epoll`로 잠들어 CPU를 쓰지 않습니다. ANR은 루프가 도는 것이 아니라 **메시지 하나를 처리하는 데 오래 걸려** 입력을 제때 처리하지 못할 때 납니다.
- **Q. `post`와 `sendMessage`의 차이는?** `post(Runnable)`도 내부에서 `Message.callback`에 Runnable을 담아 보냅니다. Message는 `what`/`arg`/`obj`로 데이터를 구분해 한 곳에서 처리할 때 씁니다.
- **Q. 백그라운드에서 UI를 바꾸면 항상 예외가 나나요?** 아닙니다. 검사는 `requestLayout` 경로에서만 일어납니다. 그리고 예외가 나면 레이아웃 상태가 망가질 수 있습니다(이 예제에서 재현).
- **Q. Handler 누수는 왜 생기나요?** `Looper → MessageQueue → Message → Handler(익명 클래스) → Activity`로 참조가 이어지기 때문입니다.

## 7. 참고
- [Handler](https://developer.android.com/reference/android/os/Handler)
- [Looper](https://developer.android.com/reference/android/os/Looper)
- [HandlerThread](https://developer.android.com/reference/android/os/HandlerThread)
- [Processes and threads overview](https://developer.android.com/guide/components/processes-and-threads)
