# 01. Handler · Looper · MessageQueue

> 안드로이드 스레드 통신의 기본 구조입니다. 백그라운드에서 일하고, 결과는 메인(UI) 스레드로 "메시지"로 넘깁니다.

## 1. 개념

| 구성 요소 | 개수 | 역할 |
|---|---|---|
| **Looper** | 스레드당 최대 1개 | `MessageQueue`에서 메시지를 하나씩 꺼내 처리하는 무한 루프. 메인 스레드는 앱 시작 때 이미 갖고 있습니다 |
| **MessageQueue** | Looper당 1개 | 처리할 `Message`/`Runnable`이 실행 시각 순으로 쌓이는 큐 |
| **Handler** | 여러 개 가능 | 특정 Looper의 큐에 작업을 넣고(`post`, `sendMessage`), **그 Looper의 스레드에서** 처리합니다 |
| **HandlerThread** | — | Looper를 가진 `Thread`. `start()` 후에 `looper`를 쓸 수 있습니다 |

UI는 **View 계층을 만든 스레드(메인)** 에서만 바꿀 수 있습니다. 그래서 백그라운드 결과는 메인 Looper에 연결된 Handler로 넘깁니다.

다른 방법과 비교:

| 방법 | 특징 |
|---|---|
| Handler/Looper | 가장 아래 계층입니다. 프레임워크(Choreographer, Activity 생명주기 콜백)도 메인 Looper로 돌아갑니다 |
| `View.post`, `Activity.runOnUiThread` | 내부적으로 메인 Handler에 post합니다 |
| Coroutine `Dispatchers.Main` | 안드로이드에서는 결국 메인 Looper의 Handler를 씁니다 → [02](../02-Coroutine-Basics) |

## 2. Setting

추가 의존성이 없습니다. `android.os.Handler`, `Looper`, `HandlerThread`, `Message`만 씁니다.

## 3. 구현 단계

### Step 1. 메인 Looper에 Runnable post
```kotlin
private val mainHandler = Handler(Looper.getMainLooper())

mainHandler.post { tvMain.text = "use handler" }
```
`post`는 큐에 넣고 **바로 반환**합니다. Runnable은 지금 처리 중인 클릭 이벤트가 끝난 **다음에** 실행됩니다.

### Step 2. HandlerThread에서 일하고 결과는 메인으로
```kotlin
private val workerThread = HandlerThread("myThread").apply { start() }  // start() 전에는 looper == null
private val workerHandler = Handler(workerThread.looper)

workerHandler.post {
    Thread.sleep(1_000)                         // myThread에서 실행
    mainHandler.post { tvMain.text = result }   // main에서 실행
}
```

### Step 3. Message에 데이터 실어 보내기
```kotlin
private val messageHandler = object : Handler(Looper.getMainLooper()) {
    override fun handleMessage(msg: Message) {
        when (msg.what) {
            MSG_USER -> tvMain.text = "Message: ${(msg.obj as User).name}"
        }
    }
}

val message = messageHandler.obtainMessage(MSG_USER, User("1", "roh"))  // 재사용 풀에서 꺼냄
messageHandler.sendMessageDelayed(message, 500)
```
`Message()`로 새로 만들지 말고 `obtainMessage()`/`Message.obtain()`을 씁니다. 처리가 끝난 메시지는 풀로 돌아가 재사용됩니다.

### Step 4. 정리
```kotlin
override fun onDestroy() {
    mainHandler.removeCallbacksAndMessages(null)   // 남은 작업이 Activity를 붙잡지 않게
    messageHandler.removeCallbacksAndMessages(null)
    workerThread.quitSafely()                      // Looper 종료 → 스레드 종료
    super.onDestroy()
}
```

## 4. 실행 결과

버튼을 누르면 화면 아래 로그와 Logcat(태그 `HandlerExample`)에 같은 내용이 찍힙니다. 아래는 2026-12-13 API 34 에뮬레이터에서 직접 확인한 결과입니다.

| 버튼 | 결과 |
|---|---|
| 1. post | `post 전 (main)` → `post 후 — Runnable 은 아직 실행 전` → `post 된 Runnable 실행 (main)`. **post 후 로그가 먼저** 찍힙니다 |
| 2. HandlerThread | `작업 시작 (thread=myThread)` → 1초 뒤 `UI 반영 (thread=main)` |
| 2-1. 백그라운드에서 UI 변경 | `CalledFromWrongThreadException: Only the original thread that created a view hierarchy can touch its views. Expected: main Calling: myThread` |
| 3. Message | `sendMessageDelayed 후 — 바로 반환` → 0.5초 뒤 `handleMessage what=MSG_USER obj=User(id=1, name=roh) (thread=main)` |

## 5. 이슈 사항 / 함정

| 증상 | 원인 | 해결 |
|---|---|---|
| `Handler(eThread.looper)`에서 NPE 또는 IllegalArgumentException | `HandlerThread.start()`를 호출하기 전이라 `looper`가 null (원래 코드의 버그) | `start()` 먼저 |
| 백그라운드에서 `setText`를 했는데 **예외가 안 날 때가 있음** | 스레드 검사는 `requestLayout()` 경로(`ViewRootImpl.checkThread`)에서만 일어납니다. 처음엔 `tv_main`이 `match_parent`라서 글자가 바뀌어도 크기가 그대로였고, 그래서 예외가 나지 않았습니다(직접 확인). `wrap_content`로 바꾸자 예외가 났습니다 | "예외가 안 나면 괜찮다"가 아닙니다. 항상 메인으로 넘깁니다 |
| Activity 메모리 누수 | 지연 메시지나 Runnable이 큐에 남아 Activity(익명 Handler 서브클래스)를 참조 | `removeCallbacksAndMessages(null)`, 또는 Handler를 정적·약한 참조로 |
| 원래 파일에 `<<<<<<< Updated upstream`이 들어 있어 빌드 실패 | git stash 충돌을 정리하지 않은 채 커밋 | Phase 0에서 정리했습니다 |

## 6. 면접 포인트

- **Q. Looper, Handler, MessageQueue의 관계는?**
  스레드 하나에 Looper 하나와 큐 하나가 있습니다. Handler는 여러 개일 수 있고, 각각 자기 Looper의 큐에 넣습니다. `handleMessage`는 Handler를 만든 스레드가 아니라 **Handler가 연결된 Looper의 스레드**에서 실행됩니다.
  - 꼬리 질문: 메인 스레드의 무한 루프가 왜 ANR이 아닌가요? 큐가 비면 `epoll`로 잠들어 CPU를 쓰지 않습니다. ANR은 "루프가 도는 것"이 아니라 **한 메시지 처리가 오래 걸려** 입력 이벤트를 제때 처리하지 못할 때 납니다.
- **Q. `post`와 `sendMessage`의 차이는?** `post(Runnable)`도 내부에서 `Message.callback`에 Runnable을 담아 보냅니다. Message는 `what`/`arg`/`obj`로 데이터를 구분해 한 곳(`handleMessage`)에서 처리할 때 씁니다.
- **Q. Handler 누수는 왜 생기나요?** 익명 내부 클래스 Handler는 바깥 Activity를 참조합니다. 큐에 지연 메시지가 남아 있으면 `Looper → MessageQueue → Message → Handler → Activity`로 참조가 이어져 GC가 회수하지 못합니다.

## 7. 참고
- [Handler](https://developer.android.com/reference/android/os/Handler)
- [Looper](https://developer.android.com/reference/android/os/Looper)
- [HandlerThread](https://developer.android.com/reference/android/os/HandlerThread)
- [Processes and threads overview](https://developer.android.com/guide/components/processes-and-threads)
