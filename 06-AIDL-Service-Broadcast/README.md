# 06. AIDL · Bound Service · BroadcastReceiver

> AIDL로 **다른 앱(다른 프로세스)** 에 있는 서비스의 메서드를 내 앱의 함수처럼 호출하는 예제입니다. 버튼을 누르면 브로드캐스트가 가고, 브로드캐스트를 받은 Receiver가 bind/unbind를 요청합니다.

원본: [Gnoam-R/AIDL_service_braodcast](https://github.com/Gnoam-R/AIDL_service_braodcast). `git subtree`로 커밋 기록을 보존한 채 가져왔습니다.

## 1. 개념

### 프로젝트 구성 (`AIDL/`)

| 모듈 | 종류 | 역할 |
|---|---|---|
| `api` | Android 라이브러리 | `.aidl` 인터페이스, Parcelable(`ServerInfo`), bind 권한 정의. server와 client가 **같은 파일**을 쓰도록 한 곳에 둡니다 |
| `server` | 앱 (`com.roh.aidl.server`) | `IMyAidlService`가 `IMyAidlInterface.Stub`을 구현해 제공합니다 |
| `client` | 앱 (`com.roh.aidl.client`) | 서비스에 bind해서 `add` / `addAsync`를 호출하고 콜백을 받습니다 |

> 원본은 Service와 Activity가 **같은 앱, 같은 프로세스**에 있었습니다. 이 경우에도 Binder를 거치기는 하지만 프로세스 경계를 넘지 않아서 IPC를 보여줄 수 없었습니다. 그래서 server와 client를 별도 APK로 나눴고, 화면에 두 pid를 함께 띄워 **서로 다른 프로세스**인지 확인할 수 있게 했습니다.

### 프로세스 간 통신 방법 비교

| 방법 | 언제 쓰나 | 특징 |
|---|---|---|
| **AIDL** | 여러 클라이언트가 **동시에** 호출하고, 메서드가 여러 개인 인터페이스가 필요할 때 | 서버의 Binder 스레드 풀에서 동시에 실행되므로 구현이 스레드 안전해야 합니다 |
| Messenger | 요청을 하나씩 순서대로 처리하면 될 때 | 내부는 AIDL이지만 Handler 하나로 직렬 처리하므로 동시성 걱정이 없습니다 (13번 예제 예정) |
| Broadcast | 1:N으로 알림을 보낼 때, 응답이 필요 없을 때 | 호출 개념이 아니고 반환값이 없습니다 |
| ContentProvider | 데이터(행/열)를 공유할 때 | 메서드 호출보다는 CRUD에 가깝습니다 |

### 호출 흐름
```
[client]                                   [server 프로세스]
Button ─sendBroadcast(setPackage)─▶ MyBroadCastReceiver
                                    └─ bindService(명시적 Intent) ──▶ IMyAidlService.onBind() → Stub
onServiceConnected(IBinder) ◀───────────────────────────────────────┘
  Stub.asInterface(binder) = Proxy
  proxy.add(3, 4) ──(Parcel 직렬화, Binder 드라이버)──▶ Stub.onTransact → add() [Binder 스레드]
  proxy.addAsync() (oneway, 즉시 반환)  ──▶ 1초 작업 → IResultCallback.onResult() ──▶ client Binder 스레드
```

## 2. Setting

### 2-1. AIDL 빌드 켜기 (`api/build.gradle.kts`)
```kotlin
buildFeatures {
    aidl = true
}
```
AGP 8부터는 기본값이 `false`이므로 Gradle 빌드 설정에서 직접 켜야 합니다. Parcelable을 쓰기 위해 `kotlin-parcelize` 플러그인도 추가합니다.

![image](https://github.com/user-attachments/assets/e4ffa72a-2c53-4738-90bb-8989dcaec0d4)

### 2-2. 권한 (`api/src/main/AndroidManifest.xml`)
```xml
<permission
    android:name="com.roh.aidl.permission.BIND_CALCULATOR"
    android:protectionLevel="signature" />
```
`signature` 레벨이라 같은 키로 서명된 앱만 이 권한을 얻을 수 있습니다. server는 `<service android:permission=...>`으로 bind할 때 이 권한을 요구하고, client는 `<uses-permission>`으로 권한을 요청합니다.

### 2-3. client의 Manifest
```xml
<uses-permission android:name="com.roh.aidl.permission.BIND_CALCULATOR" />
<queries>
    <package android:name="com.roh.aidl.server" />
</queries>
```
Android 11부터는 패키지 가시성 규칙 때문에 `<queries>`가 없으면 server 앱이 보이지 않아 bind에 실패합니다.

## 3. 구현 단계

### Step 1. `.aidl` 파일 만들기
aidl 폴더 안에 패키지 경로(`com/roh/my`)를 만들고 파일을 생성합니다.

![image](https://github.com/user-attachments/assets/42cb50d8-4cce-4154-ae84-657f2a9f0e61)

```aidl
// IMyAidlInterface.aidl
package com.roh.my;

import com.roh.my.IResultCallback;
import com.roh.my.ServerInfo;

interface IMyAidlInterface {
   int add(int n1, int n2);                    // 동기 호출
   ServerInfo getServerInfo();                 // Parcelable 반환
   void registerCallback(IResultCallback cb);
   void unregisterCallback(IResultCallback cb);
   oneway void addAsync(int n1, int n2);       // 비동기, 결과는 콜백으로
}
```
```aidl
// IResultCallback.aidl : 서버가 클라이언트를 부를 때 쓰는 인터페이스
oneway interface IResultCallback { void onResult(int n1, int n2, int result); }

// ServerInfo.aidl : Kotlin @Parcelize 클래스를 AIDL에 알려주는 선언(패키지와 이름이 같아야 합니다)
parcelable ServerInfo;
```

### Step 2. 빌드해서 생성된 코드 확인
빌드하면 `IMyAidlInterface.java`가 생성됩니다. 이 파일 안에는 **`Stub`**(Binder를 상속하며 서버가 구현)과 **`Stub.Proxy`**(클라이언트가 호출하는 대리 객체)가 inner class로 들어 있습니다.

![image](https://github.com/user-attachments/assets/83f852a2-d68f-4390-aa76-ceb7ad618c73)
![image](https://github.com/user-attachments/assets/e8dbda1a-3d81-44a4-a0a9-01f42e3bb662)

### Step 3. server: Stub 구현 (`IMyAidlService.kt`)
```kotlin
private val callbacks = RemoteCallbackList<IResultCallback>()

private val binder = object : IMyAidlInterface.Stub() {
    override fun add(n1: Int, n2: Int) = n1 + n2              // Binder 스레드에서 실행됩니다
    override fun getServerInfo() = ServerInfo(Process.myPid(), packageName)
    override fun registerCallback(cb: IResultCallback?) { cb?.let { callbacks.register(it) } }
    override fun unregisterCallback(cb: IResultCallback?) { cb?.let { callbacks.unregister(it) } }
    override fun addAsync(n1: Int, n2: Int) {
        Thread.sleep(1_000)                                    // 오래 걸리는 작업을 흉내냅니다
        notifyResult(n1, n2, n1 + n2)                          // beginBroadcast/finishBroadcast
    }
}
override fun onBind(intent: Intent): IBinder = binder
```

![image](https://github.com/user-attachments/assets/b1849f6f-cc2c-4894-b287-7bfabd156ee6)

- 원격 호출이 어느 스레드에서 실행될지는 보장되지 않습니다. 메인 스레드가 아니라 **Binder 스레드 풀**에서 실행되고, 여러 클라이언트가 동시에 호출할 수 있습니다.
- 콜백 목록은 `ArrayList`가 아니라 **`RemoteCallbackList`**로 관리합니다. 클라이언트 프로세스가 죽으면 목록에서 자동으로 빠지고, 프로세스 경계를 넘어온 Binder가 같은 클라이언트인지도 올바르게 비교해 줍니다.

### Step 4. client: 브로드캐스트로 bind/unbind 요청
```kotlin
ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
sendBroadcast(Intent(ACTION_BIND).setPackage(packageName))  // 우리 앱만 받습니다
```
Receiver는 Context를 직접 들고 있지 않고, 할 일을 람다(`onBindRequested`, `onUnbindRequested`)로 받습니다. `onDestroy`에서 `unregisterReceiver`로 해제합니다.

### Step 5. client: 서비스에 연결
```kotlin
val intent = Intent("com.roh.aidl.action.BIND_CALCULATOR").setPackage("com.roh.aidl.server")
isBound = bindService(intent, connection, Context.BIND_AUTO_CREATE)

override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
    aidlService = IMyAidlInterface.Stub.asInterface(service)   // 다른 프로세스라면 Proxy가 반환됩니다
    service.linkToDeath(deathRecipient, 0)                    // 서버가 죽으면 알림을 받습니다
    aidlService.registerCallback(resultCallback)
}
```
- 다른 앱의 서비스는 **명시적 Intent**(`setPackage`)로만 bind할 수 있습니다.
- `isBound` 플래그로 상태를 관리해서 unbind가 중복되지 않게 막습니다.

### Step 6. client: 호출
```kotlin
// 동기 호출은 서버가 응답할 때까지 호출한 스레드를 막으므로 메인 스레드에서 부르지 않습니다
lifecycleScope.launch {
    val r = withContext(Dispatchers.IO) { runCatching { remote.add(n1, n2) } }
}
remote.addAsync(n1, n2)   // oneway라서 바로 반환됩니다. 결과는 resultCallback(Binder 스레드)으로 옵니다 → runOnUiThread
```

## 4. 실행 결과

**실행 방법**: `AIDL/` 폴더를 Android Studio로 열고 `server`와 `client`를 각각 Run합니다. 터미널에서는 `./gradlew :server:installDebug :client:installDebug`로 설치합니다. 로그는 Logcat 태그 `AidlClient`, `AidlServer`, `MyBroadCastReceiver`로 확인합니다.

아래는 2026-12-13에 API 34 에뮬레이터에서 client를 먼저 설치하고 server를 나중에 설치한 상태로 직접 확인한 결과입니다.

| 동작 | 화면 / 로그 |
|---|---|
| bind | `연결됨 client pid=32202 / server pid=4668` ← **pid가 다릅니다 = 실제 IPC** |
| add (동기) | `sync: 3 + 4 = 7` |
| addAsync | 누르자마자 `async 요청 보냄…`이 나오고, 약 1초 뒤 `async: 3 + 4 = 7` |
| check | `isBound=true, connected=true, binderAlive=true` |
| unbind를 두 번 | 첫 번째: `AidlServer: onUnbind → onDestroy`. 두 번째: `not bound — unbind 생략` (크래시 없음) |
| unbind 뒤 add | `먼저 bind 하세요` |
| `adb shell am force-stop com.roh.aidl.server` | `onServiceDisconnected` → `binderDied: 서버 프로세스 종료`. client는 계속 살아 있습니다 |
| 그 뒤 unbind → bind | 정상적으로 다시 연결되고 server pid가 새 값(20212)으로 바뀝니다 |

client 화면(2026-12-13, 같은 에뮬레이터에서 다시 찍음):

| 처음 (연결 안 됨) | bind 후 (pid가 다름) |
|---|---|
| ![initial](docs/images/run-01-initial.png) | ![bound](docs/images/run-02-bound.png) |

| add (동기) | addAsync (oneway + 콜백) | server force-stop 뒤 (binderDied) |
|---|---|---|
| ![add](docs/images/run-03-add.png) | ![async](docs/images/run-04-async.png) | ![killed](docs/images/run-05-server-killed.png) |

> 확인하지 못한 것: 서버가 **비정상 종료(crash/kill)** 된 뒤 `BIND_AUTO_CREATE`로 자동 재연결되는지. 이번에 쓴 에뮬레이터는 production 이미지라서 `adb root`와 다른 앱의 `kill`이 막혀 있었습니다. 확인하려면 Google APIs(Play Store가 없는) 이미지에서 `adb root && adb shell kill -9 $(adb shell pidof com.roh.aidl.server)`를 실행하거나, Android Studio Logcat의 "Terminate application"으로 server를 종료한 뒤 `onServiceConnected`가 다시 오는지 보면 됩니다.

## 5. 이슈 사항 / 함정

### 5-1. clean하면 Stub 클래스를 찾을 수 없다는 빌드 오류 (원본에서 겪은 이슈)
![image](https://github.com/user-attachments/assets/c125ad21-dd45-49be-9454-86bb884bfe56)

생성된 `IMyAidlInterface.java`를 바탕으로 코드를 작성했는데, clean project를 하면 이 파일이 지워져서 생기는 오류입니다. 다시 빌드하면 AIDL에서 Java 파일이 새로 생성되어 정상으로 돌아옵니다. `.aidl`을 고친 뒤에도 빌드를 한 번 해야 IDE가 바뀐 시그니처를 인식합니다.

### 5-2. 앱 2개 구성에서 생기는 함정
| 증상 | 원인 | 해결 |
|---|---|---|
| `bindService()`가 `false`를 반환 | Android 11 이상 패키지 가시성 | client에 `<queries><package>` 선언 |
| `bindService()`에서 `IllegalArgumentException: Service Intent must be explicit` | 다른 앱 서비스를 암시적 Intent로 bind | `setPackage()` 또는 `setComponent()` |
| `SecurityException: Not allowed to bind` | client가 권한을 받지 못함. 특히 **권한을 정의한 앱보다 사용하는 앱이 먼저 설치되면** 권한이 부여되지 않음 | 권한 정의를 `api` 모듈에 두어 **두 앱 모두 정의**하게 함. 그러면 설치 순서와 상관없음 (위 실행 결과는 client를 먼저 설치하고 확인) |
| 두 번째 `unbindService()`에서 `IllegalArgumentException: Service not registered` | 원본은 unbind한 뒤 상태를 초기화하지 않음 | `isBound` 플래그로 관리 |
| `onServiceDisconnected`가 unbind할 때 불리지 않음 | **정상** 동작. 이 콜백은 서버 프로세스가 비정상 종료됐을 때만 불림 | 정리 코드는 unbind 쪽에 둠 |
| 서버의 `beginBroadcast()`에서 `IllegalStateException` | 두 Binder 스레드가 동시에 `beginBroadcast()`를 호출 | `synchronized(callbacks)` |
| 동기 호출로 화면이 멈추거나 ANR | 메인 스레드에서 원격 호출 | `Dispatchers.IO`에서 호출하거나 `oneway`와 콜백 사용 |

### 5-3. 원본 코드에서 바꾼 점
- `getRunningServices()`로 서비스 실행 여부를 확인하던 방식을 없앴습니다. API 26부터 폐기됐고 자기 앱 서비스만 보입니다. 지금은 우리가 가진 Binder로 `pingBinder()`를 호출해 판단합니다.
- 브로드캐스트 액션 이름 `com.roh.navi.BOOT_COMPLETED`를 바꿨습니다. 시스템 액션 `android.intent.action.BOOT_COMPLETED`와 헷갈리기 때문입니다.
- Receiver가 Activity Context를 붙잡고 있던 구조를 고쳤고, Receiver를 해제하지 않던 문제도 고쳤습니다.

## 6. 면접 포인트

- **Q. AIDL 메서드는 어느 스레드에서 실행되나요?**
  다른 프로세스에서 온 호출은 서버의 Binder 스레드 풀에서 실행됩니다. 그래서 구현이 스레드 안전해야 합니다. 같은 프로세스에서 호출하면 호출한 스레드에서 그대로 실행됩니다. 동기 호출은 클라이언트의 호출 스레드를 막으므로 메인 스레드에서 부르면 안 됩니다.
  - 꼬리 질문: `oneway`는 무엇이 다른가요? 즉시 반환되고 반환값이 없습니다. 같은 Binder 객체로 보낸 oneway 호출은 순서대로 처리됩니다.
- **Q. AIDL과 Messenger 중 무엇을 고르나요?**
  여러 요청을 동시에 처리해야 하고 메서드가 많으면 AIDL, 요청을 하나씩 순서대로 처리해도 되면 Messenger를 고릅니다.
- **Q. 서버 프로세스가 죽은 것을 클라이언트는 어떻게 아나요?**
  `linkToDeath`(DeathRecipient)와 `onServiceDisconnected`로 압니다. 죽은 서버를 호출하면 `DeadObjectException`(RemoteException)이 납니다.
- **Q. 콜백 목록을 왜 List가 아니라 RemoteCallbackList로 관리하나요?**
  클라이언트가 죽으면 자동으로 정리되고, 프로세스를 넘어온 Binder가 같은 대상인지 올바르게 비교되기 때문입니다.

## 7. 참고
- [Android Interface Definition Language (AIDL)](https://developer.android.com/develop/background-work/services/aidl)
- [Bound services overview](https://developer.android.com/develop/background-work/services/bound-services)
- [Package visibility](https://developer.android.com/training/package-visibility)
- [Broadcasts overview](https://developer.android.com/develop/background-work/background-tasks/broadcasts)
