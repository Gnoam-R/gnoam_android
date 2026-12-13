# 19. BLE (Bluetooth Low Energy) — Peripheral · Central · GATT

> 앱 두 개로 BLE 통신을 끝까지 해 봅니다. **Peripheral** 앱은 GATT 서버를 열고 광고합니다. **Central** 앱은 스캔하고, 연결하고, 읽고, 쓰고, 알림을 받습니다. 외부 BLE 기기 없이 **에뮬레이터 두 대**(가상 블루투스)로 확인했습니다.

| Peripheral (에뮬레이터 1) | Central (에뮬레이터 2) |
|---|---|
| ![peripheral](docs/images/p-02-notify.png) | ![central](docs/images/c-03-notify.png) |

## 0. 이 예제에서 하는 작업

| 순서 | 작업 | 파일 |
|---|---|---|
| 1 | 멀티 모듈 프로젝트 구성 (common / peripheral / central) | `settings.gradle.kts`, 각 `build.gradle.kts` |
| 2 | 두 앱이 공유하는 GATT 계약(UUID, 값 인코딩) + 테스트 | `common/.../BleProtocol.kt`, `BleProtocolTest.kt` |
| 3 | 권한 선언 (Android 11 이하 / 12 이상 분리) | 두 앱의 `AndroidManifest.xml` |
| 4 | Peripheral: GATT 서버에 서비스·특성·CCCD 추가 | `peripheral/.../MainActivity.kt` |
| 5 | Peripheral: 광고 (광고 패킷 + 스캔 응답) | `peripheral/.../MainActivity.kt` |
| 6 | Peripheral: 읽기·쓰기·구독 요청에 응답, notify 보내기 | `peripheral/.../MainActivity.kt` |
| 7 | Central: 서비스 UUID 필터로 스캔 | `central/.../MainActivity.kt` |
| 8 | Central: GATT 작업 큐 + 테스트 | `central/.../GattQueue.kt`, `GattQueueTest.kt` |
| 9 | Central: 연결 → MTU → 서비스 탐색 → 알림 구독 | `central/.../MainActivity.kt` |
| 10 | Central: read / write, 연결 끊기와 `close()` | `central/.../MainActivity.kt` |
| 11 | 에뮬레이터 두 대로 실행 | — |

```
19-BLE/
├── settings.gradle.kts          include(":common", ":peripheral", ":central")
├── common/      BleProtocol.kt   ← UUID, counter/message 인코딩, slice(offset)
├── peripheral/  MainActivity.kt  ← GATT 서버 + 광고 (패키지 com.gnoam.ble.peripheral)
└── central/     MainActivity.kt  ← 스캔 + GATT 클라이언트 (패키지 com.gnoam.ble.central)
                 GattQueue.kt     ← GATT 작업을 한 번에 하나씩 실행
```

## 1. 개념

### 역할 두 쌍

| 계층 | 역할 A | 역할 B | 이 예제 |
|---|---|---|---|
| GAP (찾기·연결) | **Peripheral**: 광고하고 연결을 기다림 | **Central**: 스캔하고 연결을 시작 | peripheral 앱 / central 앱 |
| GATT (데이터) | **Server**: 데이터(속성)를 가짐 | **Client**: 데이터를 읽고 씀 | 보통 Peripheral=Server, Central=Client |

GAP 역할과 GATT 역할은 별개입니다. 휴대폰(Central)이 GATT 서버가 되는 경우도 있습니다. 그래도 대부분은 위 조합입니다.

### GATT 구조

```
Service 8d5c0001-…  (primary)
├─ Characteristic Counter 8d5c0002-…   READ | NOTIFY    값: Int 4바이트 (little-endian)
│   └─ Descriptor CCCD 0x2902          Central 이 01 00 을 쓰면 알림 구독
└─ Characteristic Message 8d5c0003-…   READ | WRITE     값: UTF-8 문자열
```

- **Characteristic**: 값 하나와 속성(READ, WRITE, NOTIFY …)을 가진 데이터 단위입니다.
- **CCCD (0x2902)**: 알림을 켜고 끄는 표준 디스크립터입니다. Central이 여기에 `01 00`을 써야 Peripheral이 notify를 보냅니다.
- **MTU**: 한 번에 오가는 ATT 패킷 크기입니다. 기본값은 23이라 값은 20바이트(MTU-3)씩 오갑니다. 협상해서 키웁니다.
- 표준 서비스(예: 심박 0x180D)는 16비트 UUID를 씁니다. 자체 서비스는 128비트 UUID를 직접 정합니다.

### 연결 순서 (이 예제의 실제 로그 순서)

```
Peripheral                              Central
openGattServer + addService
  └ onServiceAdded → startAdvertising ─ ─ ─▶ startScan(filter=서비스 UUID)
                                           onScanResult → stopScan
                    ◀──────────────────── connectGatt(TRANSPORT_LE)
onConnectionStateChange(CONNECTED)         onConnectionStateChange(CONNECTED)
onMtuChanged(517)   ◀──────────────────── requestMtu(517)   → onMtuChanged
                    ◀──────────────────── discoverServices  → onServicesDiscovered
onDescriptorWriteRequest(01 00) ◀──────── writeDescriptor(CCCD) → onDescriptorWrite
notifyCharacteristicChanged ─────────────▶ onCharacteristicChanged
onCharacteristicRead/WriteRequest ◀─────── read/writeCharacteristic → 콜백
```

### Classic Bluetooth와 비교

| | BLE | Classic (BR/EDR) |
|---|---|---|
| 용도 | 센서, 웨어러블, 비콘, 차량 키 | 오디오(A2DP), 파일 전송, 시리얼(SPP) |
| 데이터 모델 | GATT 속성 읽기·쓰기·알림 | 스트림 소켓(RFCOMM) |
| 연결 전 | 광고·스캔 | 페어링·검색(inquiry) |
| 전력 | 낮음 | 높음 |

## 2. Setting

### 2-1. 모듈 구성
📁 `settings.gradle.kts`
```kotlin
rootProject.name = "BLE"
include(":common", ":peripheral", ":central")
```
`common`은 Android 라이브러리이고, 두 앱이 `implementation(project(":common"))`로 씁니다. 추가 라이브러리는 없습니다. 프레임워크의 `android.bluetooth`, `android.bluetooth.le`만 씁니다.

### 2-2. 권한
Android 12(API 31)부터 블루투스 권한이 **하는 일별 런타임 권한**으로 나뉘었습니다.

| 하는 일 | Android 12+ | Android 11 이하 |
|---|---|---|
| 스캔 | `BLUETOOTH_SCAN` | `BLUETOOTH_ADMIN` + **위치 권한**(10~11은 `ACCESS_FINE_LOCATION`, 6~9는 COARSE도 가능). 10~11은 기기의 위치 설정도 켜져 있어야 결과가 옴 |
| 광고 | `BLUETOOTH_ADVERTISE` | `BLUETOOTH_ADMIN` |
| 연결·GATT·기기 이름 | `BLUETOOTH_CONNECT` | `BLUETOOTH` |

📁 `central/src/main/AndroidManifest.xml`
```xml
<uses-feature android:name="android.hardware.bluetooth_le" android:required="true" />

<uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" android:maxSdkVersion="30" />

<!-- 스캔 결과로 위치를 추정하지 않는다고 선언 → Android 12+ 에서는 위치 권한이 필요 없다 -->
<uses-permission android:name="android.permission.BLUETOOTH_SCAN"
    android:usesPermissionFlags="neverForLocation" tools:targetApi="s" />
<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
```
📁 `peripheral/src/main/AndroidManifest.xml`
```xml
<uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.BLUETOOTH_ADVERTISE" />
<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
```
> `neverForLocation`을 선언하면 일부 비콘 광고는 스캔 결과에서 걸러질 수 있습니다(공식 문서). 비콘으로 위치를 추정하는 앱은 이 플래그 대신 `ACCESS_FINE_LOCATION`을 선언합니다.

런타임 요청은 `ActivityResultContracts.RequestMultiplePermissions()`로 합니다.
```kotlin
private val requiredPermissions =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
```

## 3. 구현 단계

### Step 1. 공유 계약 만들기
📁 `common/src/main/java/com/gnoam/ble/common/BleProtocol.kt`

두 앱이 같은 UUID와 같은 바이트 형식을 써야 하므로 한 곳에 둡니다. **BLE 값은 그냥 바이트 배열**이라, 정수의 바이트 순서(endian)와 문자열 인코딩을 직접 정해야 합니다.

```kotlin
object BleProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("8d5c0001-6a2f-4b8e-9f3c-1b2a3c4d5e6f")
    val COUNTER_UUID: UUID = UUID.fromString("8d5c0002-6a2f-4b8e-9f3c-1b2a3c4d5e6f")
    val MESSAGE_UUID: UUID = UUID.fromString("8d5c0003-6a2f-4b8e-9f3c-1b2a3c4d5e6f")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    const val MAX_ATTRIBUTE_LENGTH = 512

    fun encodeCounter(value: Int): ByteArray = byteArrayOf(            // little-endian
        (value and 0xFF).toByte(), (value shr 8 and 0xFF).toByte(),
        (value shr 16 and 0xFF).toByte(), (value shr 24 and 0xFF).toByte())

    fun decodeCounter(bytes: ByteArray?): Int? { if (bytes == null || bytes.size != 4) return null; ... }

    fun encodeMessage(text: String): ByteArray   // UTF-8, 512바이트를 넘으면 코드 포인트 단위로 자름(이모지 반쪽 방지)
    fun slice(value: ByteArray, offset: Int): ByteArray?   // 긴 읽기(Read Blob) 응답용
}
```
✅ **확인**: `./gradlew :common:testDebugUnitTest` → `BleProtocolTest` 5개 통과(왕복 변환, 잘못된 길이, 한글·이모지 512바이트 자르기, offset 범위).

> 처음에는 `Char` 단위로 길이를 셌습니다. 그러면 이모지(서로게이트 쌍)의 반쪽이 각각 `?` 1바이트로 계산되어, 이모지 200개가 400바이트로 세어지고 실제로는 800바이트가 됩니다. 코드 리뷰에서 발견해 코드 포인트 단위로 고치고 테스트를 추가했습니다.

### Step 2. Peripheral: GATT 서버와 서비스
📁 `peripheral/src/main/java/com/gnoam/ble/peripheral/MainActivity.kt`

1. 광고 기능부터 확인합니다. 광고를 지원하지 않는 컨트롤러에서는 `bluetoothLeAdvertiser`가 `null`입니다.
2. `openGattServer`로 서버를 열고 서비스를 추가합니다.
3. **광고는 `onServiceAdded`에서 시작합니다.** 서비스가 등록되기 전에 Central이 연결하면 서비스 탐색 결과가 비어 있습니다.

```kotlin
advertiser = adapter.bluetoothLeAdvertiser ?: run { log("BLE 광고 미지원"); return }
gattServer = bluetoothManager.openGattServer(this, serverCallback)
gattServer?.addService(buildService())          // → onServiceAdded

private fun buildService(): BluetoothGattService {
    val service = BluetoothGattService(BleProtocol.SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
    val counterChar = BluetoothGattCharacteristic(BleProtocol.COUNTER_UUID,
        PROPERTY_READ or PROPERTY_NOTIFY, PERMISSION_READ)
    counterChar.addDescriptor(BluetoothGattDescriptor(BleProtocol.CCCD_UUID,
        BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))  // notify 에는 CCCD 필수
    val messageChar = BluetoothGattCharacteristic(BleProtocol.MESSAGE_UUID,
        PROPERTY_READ or PROPERTY_WRITE, PERMISSION_READ or PERMISSION_WRITE)
    service.addCharacteristic(counterChar)
    service.addCharacteristic(messageChar)
    return service
}
```

### Step 3. Peripheral: 광고
📁 `peripheral/.../MainActivity.kt`

레거시 광고 패킷은 **31바이트**입니다. flags(3) + 128비트 UUID(18) = 21바이트라서 기기 이름까지 넣으면 넘치기 쉽습니다. 이름은 **스캔 응답(scan response)** 에 따로 싣습니다.
```kotlin
val settings = AdvertiseSettings.Builder()
    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
    .setConnectable(true)                      // false 면 연결 불가(비콘)
    .build()
val data = AdvertiseData.Builder()
    .addServiceUuid(ParcelUuid(BleProtocol.SERVICE_UUID))
    .setIncludeDeviceName(false)
    .build()
val scanResponse = AdvertiseData.Builder().setIncludeDeviceName(true).build()
advertiser?.startAdvertising(settings, data, scanResponse, advertiseCallback)
```
✅ **확인**: `onServiceAdded status=0` → `광고 시작 (connectable=true)`.

![광고 시작](docs/images/p-01-advertising.png)

### Step 4. Peripheral: 요청에 응답하기
📁 `peripheral/.../MainActivity.kt` (`BluetoothGattServerCallback`)

GATT 서버의 핵심 규칙은 **모든 읽기 요청과, 응답이 필요한 쓰기 요청에 반드시 `sendResponse`** 하는 것입니다. 빠뜨리면 Central은 응답을 기다리다 타임아웃으로 끊깁니다.

```kotlin
override fun onCharacteristicReadRequest(device: BluetoothDevice, requestId: Int, offset: Int,
                                         characteristic: BluetoothGattCharacteristic) {
    val value = when (characteristic.uuid) {
        BleProtocol.COUNTER_UUID -> BleProtocol.encodeCounter(counter)
        BleProtocol.MESSAGE_UUID -> BleProtocol.encodeMessage(message)
        else -> null
    }
    if (value == null) { gattServer?.sendResponse(device, requestId, GATT_READ_NOT_PERMITTED, 0, null); return }
    // 값이 MTU-3 보다 길면 Central 스택이 offset 을 늘려 가며 다시 읽는다(Read Blob)
    val part = BleProtocol.slice(value, offset)
    if (part == null) gattServer?.sendResponse(device, requestId, GATT_INVALID_OFFSET, offset, null)
    else gattServer?.sendResponse(device, requestId, GATT_SUCCESS, offset, part)
}

override fun onCharacteristicWriteRequest(device: BluetoothDevice, requestId: Int,
        characteristic: BluetoothGattCharacteristic, preparedWrite: Boolean,
        responseNeeded: Boolean, offset: Int, value: ByteArray) {
    val status = when {
        characteristic.uuid != BleProtocol.MESSAGE_UUID -> GATT_WRITE_NOT_PERMITTED
        preparedWrite || offset != 0 -> GATT_REQUEST_NOT_SUPPORTED   // 긴 쓰기(Prepare Write)는 미지원
        else -> { message = BleProtocol.decodeMessage(value); GATT_SUCCESS }
    }
    if (responseNeeded) gattServer?.sendResponse(device, requestId, status, offset, null)
}

override fun onDescriptorWriteRequest(..., descriptor: BluetoothGattDescriptor, ..., value: ByteArray) {
    if (descriptor.uuid == BleProtocol.CCCD_UUID) {
        if (value.contentEquals(ENABLE_NOTIFICATION_VALUE)) subscribers.add(device)
        else if (value.contentEquals(DISABLE_NOTIFICATION_VALUE)) subscribers.remove(device)
    }
    if (responseNeeded) gattServer?.sendResponse(device, requestId, GATT_SUCCESS, offset, null)
}
```
콜백은 **Binder 스레드**에서 옵니다. 그래서 구독자 집합은 `Collections.synchronizedSet`으로 만들고, 화면 갱신은 `runOnUiThread`로 넘깁니다.

### Step 5. Peripheral: notify
📁 `peripheral/.../MainActivity.kt`

구독한(CCCD에 `01 00`을 쓴) 기기에만 보냅니다. API 33부터는 값을 인자로 넘기는 오버로드를 씁니다.
```kotlin
counter++
val value = BleProtocol.encodeCounter(counter)
for (device in subscribers.toList()) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        server.notifyCharacteristicChanged(device, characteristic, false, value)   // 반환: BluetoothStatusCodes
    } else {
        characteristic.value = value                                            // deprecated
        server.notifyCharacteristicChanged(device, characteristic, false)
    }
}
// 다음 notify 는 onNotificationSent 를 받은 뒤에 보내는 것이 안전하다
```
`confirm = false`는 notification(확인 응답 없음), `true`는 indication(확인 응답 있음)입니다.

✅ **확인**: counter +1을 두 번 누르면 `notify counter=1 → … (result=0)`, `notify 전송 완료 … status=0`이 차례로 찍힙니다.

![notify 보내기](docs/images/p-02-notify.png)

### Step 6. Central: 스캔
📁 `central/src/main/java/com/gnoam/ble/central/MainActivity.kt`

1. **`ScanFilter`로 서비스 UUID를 거릅니다.** 필터가 없으면 주변의 모든 광고를 받고, 화면이 꺼지면 결과가 오지 않습니다.
2. **스캔은 반드시 멈춥니다.** 여기서는 하나를 찾거나 10초가 지나면 멈춥니다.

```kotlin
val filters = listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(BleProtocol.SERVICE_UUID)).build())
val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
scanner.startScan(filters, settings, scanCallback)
mainHandler.postDelayed({ stopScan() }, 10_000L)

override fun onScanResult(callbackType: Int, result: ScanResult) {
    if (foundDevice?.address == result.device.address) return    // 같은 기기의 반복 광고 무시
    foundDevice = result.device
    log("발견: ${result.scanRecord?.deviceName} ${result.device.address} RSSI=${result.rssi}dBm")
    stopScan()
}
```
✅ **확인**: `발견: Car on arm64 emulator 57:1A:28:F2:3D:B7 RSSI=20dBm`. 이름은 스캔 응답에서 왔습니다.

![스캔](docs/images/c-01-scan.png)

### Step 7. Central: GATT 작업 큐
📁 `central/src/main/java/com/gnoam/ble/central/GattQueue.kt`

`BluetoothGatt`은 **한 번에 작업 하나**만 처리합니다. 앞 작업의 콜백이 오기 전에 다음 read/write/discover/MTU를 호출하면 `false`가 반환되고 그 작업은 실행되지 않습니다(Step 10에서 직접 확인). 그래서 작업을 줄 세웁니다.
```kotlin
class GattQueue(private val log: (String) -> Unit = {}) {
    private class Operation(val name: String, val start: () -> Boolean)
    private val pending = ArrayDeque<Operation>()
    private var current: Operation? = null

    @Synchronized fun enqueue(name: String, start: () -> Boolean) {
        pending.addLast(Operation(name, start)); if (current == null) startNext()
    }
    @Synchronized fun complete() { current = null; startNext() }   // 각 콜백에서 호출
    @Synchronized fun clear() { pending.clear(); current = null }  // 연결이 끊기면

    private fun startNext() {
        while (current == null && pending.isNotEmpty()) {
            val op = pending.removeFirst(); current = op
            if (!op.start()) { log("${op.name}: 시작 실패 → 건너뜀"); current = null }  // 큐가 멈추지 않게
        }
    }
}
```
Android와 무관한 순수 Kotlin이라 JVM에서 테스트합니다.
✅ **확인**: `GattQueueTest` 3개 통과(complete 전에는 다음 작업을 시작하지 않음 / 시작에 실패한 작업은 건너뜀 / clear 뒤에 온 콜백은 무시).

> 실제 앱에서는 **타임아웃**도 넣어야 합니다. 콜백이 끝내 오지 않으면 큐가 영원히 멈춥니다. 이 예제는 단순하게 두려고 생략했습니다.

### Step 8. Central: 연결부터 알림 구독까지
📁 `central/.../MainActivity.kt`

1. `connectGatt(…, autoConnect = false, …, TRANSPORT_LE)`: 바로 연결을 시도합니다. `TRANSPORT_LE`는 듀얼 모드 기기에 Classic으로 붙는 것을 막습니다.
2. 연결되면 **MTU 요청 → 서비스 탐색**을 큐에 넣습니다.
3. 서비스를 찾으면 알림을 켭니다. 이때 **두 가지를 모두** 해야 합니다.
   - `setCharacteristicNotification`: 로컬 스택에 "이 특성의 알림을 앱으로 넘겨 달라"고 등록합니다. 원격으로는 아무것도 보내지 않습니다.
   - CCCD에 `01 00` 쓰기: 이걸 해야 Peripheral이 실제로 알림을 보냅니다.

```kotlin
gatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)

override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
    if (status != BluetoothGatt.GATT_SUCCESS) { closeGatt(g); return }   // 133 등: close 하고 처음부터
    when (newState) {
        BluetoothProfile.STATE_CONNECTED -> {
            queue.enqueue("requestMtu") { g.requestMtu(517) }
            queue.enqueue("discoverServices") { g.discoverServices() }
        }
        BluetoothProfile.STATE_DISCONNECTED -> closeGatt(g)
    }
}
override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { queue.complete() }
override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
    g.getService(BleProtocol.SERVICE_UUID)?.getCharacteristic(BleProtocol.COUNTER_UUID)?.let { enableNotification(g, it) }
    queue.complete()
}

private fun enableNotification(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
    g.setCharacteristicNotification(c, true)
    val cccd = c.getDescriptor(BleProtocol.CCCD_UUID) ?: return
    queue.enqueue("CCCD 쓰기") {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            g.writeDescriptor(cccd, ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        else { cccd.value = ENABLE_NOTIFICATION_VALUE; g.writeDescriptor(cccd) }
    }
}
```
API 33부터 콜백이 **값을 인자로 받는** 오버로드로 바뀌었습니다. 예전 방식(`characteristic.value`)은 다음 알림이 오면 값이 덮어써질 수 있어 deprecated 되었습니다. minSdk 24도 지원하려고 두 가지를 모두 구현합니다(33+에서는 새 메서드만 호출됨).
```kotlin
override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) =
    handleNotification(c, value)                                        // API 33+

@Deprecated("API 33")
override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) =
    handleNotification(c, c.value?.copyOf() ?: byteArrayOf())           // API 32 이하: 바로 복사
```
✅ **확인**: `MTU=517` → `서비스 찾음 (특성 2개)` → `CCCD 쓰기 status=0` → 상태 `연결됨 — 준비 완료`. Peripheral에서 notify를 보내면 `notify ← counter=1`, `notify ← counter=2`가 옵니다.

| 연결 완료 | 알림 수신 |
|---|---|
| ![연결](docs/images/c-02-connected.png) | ![notify](docs/images/c-03-notify.png) |

### Step 9. Central: read / write
📁 `central/.../MainActivity.kt`

```kotlin
private fun readBoth() {
    queue.enqueue("read counter") { g.readCharacteristic(counter) }
    queue.enqueue("read message") { g.readCharacteristic(message) }
}
```
✅ **확인 (read)**: 버튼 한 번에 `read counter status=0 → 2`, `read message status=0 → ""`가 차례로 나옵니다. 큐가 첫 번째 콜백을 받은 뒤에 두 번째를 보냈기 때문입니다.

![큐로 read 2번](docs/images/c-04-read-queue.png)

```kotlin
private fun writeMessage(text: String) {
    val bytes = BleProtocol.encodeMessage(text)
    queue.enqueue("write message") {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            g.writeCharacteristic(c, bytes, WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        else { c.writeType = WRITE_TYPE_DEFAULT; c.value = bytes; g.writeCharacteristic(c) }
    }
}
```
| 쓰기 타입 | ATT 동작 | 콜백 |
|---|---|---|
| `WRITE_TYPE_DEFAULT` | Write Request (응답 있음) | Peripheral `sendResponse` 후 `onCharacteristicWrite` |
| `WRITE_TYPE_NO_RESPONSE` | Write Command (응답 없음, 빠름) | 응답을 기다리지 않음 |

✅ **확인**: 쓰기 후 다시 읽으면 `read message status=0 → "hello ble"`가 나옵니다. Peripheral 화면에도 `message=hello ble`이 보입니다.

| Central: 쓰기 후 다시 읽기 | Peripheral: 받은 요청 |
|---|---|
| ![write](docs/images/c-06-write-read.png) | ![received](docs/images/p-03-write-received.png) |

### Step 10. (실패 예제) 큐 없이 연달아 호출하기
📁 `central/.../MainActivity.kt`
```kotlin
val first = g.readCharacteristic(counter)
val second = g.readCharacteristic(message)   // 앞 read 의 콜백이 오기 전
log("큐 없이: read counter → $first, 바로 이어서 read message → $second")
```
✅ **확인**: `큐 없이: read counter → true, 바로 이어서 read message → false`. 두 번째 요청은 **반환값 `false` 말고는 예외도 콜백도 없이** 버려집니다. 반환값을 확인하지 않으면 조용히 사라지는 셈입니다. Peripheral 로그에도 Counter 읽기 요청만 찍힙니다.

![큐 없이](docs/images/c-05-read-no-queue.png)

### Step 11. 연결 끊기와 정리
📁 `central/.../MainActivity.kt`

```kotlin
private fun disconnect() { gatt?.disconnect() }          // → onConnectionStateChange(DISCONNECTED)

private fun closeGatt(g: BluetoothGatt) {
    queue.clear()
    g.close()        // ⚠ close 하지 않으면 클라이언트 슬롯이 남는다(앱당·시스템 전체 개수 제한)
    if (gatt == g) gatt = null
}
```
`disconnect()`는 연결만 끊고 `BluetoothGatt` 객체는 남깁니다. 다시 쓰지 않을 거면 `close()`까지 해야 합니다.

✅ **확인**: `disconnect 요청` → `연결 끊김`, 상태 `연결 안 됨`.

![끊기](docs/images/c-07-disconnected.png)

### Step 12. 에뮬레이터 두 대로 실행
에뮬레이터에는 **netsim**(가상 블루투스 컨트롤러)이 들어 있습니다. 같은 Mac에서 뜬 에뮬레이터들은 netsimd 프로세스 하나에 붙어서 서로 BLE로 보입니다. `-read-only`로 띄우면 같은 AVD를 두 번 띄울 수 있습니다.
```bash
emulator -avd Pleos_Connect_v2_1_0 -no-window -read-only -no-snapshot -port 5554
```
```bash
emulator -avd Pleos_Connect_v2_1_0 -no-window -read-only -no-snapshot -port 5556
```
```bash
cd 19-BLE && ./gradlew assembleDebug testDebugUnitTest
```
```bash
adb -s emulator-5554 install -r -g peripheral/build/outputs/apk/debug/peripheral-debug.apk
```
```bash
adb -s emulator-5556 install -r -g central/build/outputs/apk/debug/central-debug.apk
```
`-g`는 런타임 권한을 설치할 때 허용합니다. 블루투스 상태는 `adb shell dumpsys bluetooth_manager`, 켜고 끄기는 `adb shell cmd bluetooth_manager disable|enable`로 합니다.

## 4. 실행 결과

2026-12-13, 로컬 AVD `Pleos_Connect_v2_1_0`(API 34 Automotive, emulator 37.1.11) 두 대에서 직접 확인했습니다. 로그 태그는 `BlePeripheral`, `BleCentral`입니다.

| 단계 | Central 로그 | Peripheral 로그 |
|---|---|---|
| 서버·광고 | — | `onServiceAdded status=0` → `광고 시작 (connectable=true)` |
| 스캔 | `발견: Car on arm64 emulator 57:1A:28:F2:3D:B7 RSSI=20dBm` | — |
| 연결·MTU | `MTU=517 status=0 (한 번에 514바이트)` | `연결됨: 6F:8A:…`, `MTU 협상됨: 517` |
| 서비스·구독 | `서비스 찾음 (특성 2개)`, `CCCD 쓰기 status=0` | `CCCD 쓰기 01 00 → 구독자 1명` |
| notify ×2 | `notify ← counter=1`, `notify ← counter=2` | `notify counter=N → … (result=0)`, `notify 전송 완료 status=0` |
| 큐로 read 2번 | `read counter → 2`, `read message → ""` | Counter, Message 읽기 요청 2건 |
| 큐 없이 read 2번 | `read counter → true, … read message → false` | Counter 읽기 요청 **1건만** |
| write → read | `message 쓰기 완료 status=0`, `read message → "hello ble"` | `write 요청 Message 9바이트 → status=0 "hello ble"` |
| disconnect | `disconnect 요청` → `연결 끊김` | **연결 끊김 콜백 없음** (아래 5-1) |

단위 테스트: `BleProtocolTest` 5개, `GattQueueTest` 3개 통과.

관찰한 것:
- Peripheral 주소는 실행할 때마다 달랐습니다(`7B:63:…`, `5F:D9:…`, `57:1A:…`). 광고에 **랜덤 private 주소**를 쓰기 때문입니다. 주소를 저장해 두고 다시 찾는 방식은 믿을 수 없습니다.
- 에뮬레이터의 `RSSI=20dBm`은 가상 값입니다. 실제 기기는 보통 음수(-40 ~ -100dBm)입니다.

**확인하지 못한 것**
- API 32 이하 경로(deprecated `characteristic.value` 방식, 위치 권한 요청): 이번 기기는 API 34라 새 API만 실행되었습니다.
- 긴 읽기(Read Blob, offset > 0): MTU가 517로 협상되어 한 번에 다 읽혔습니다. `slice`는 단위 테스트로만 확인했습니다.
- GATT 오류 133, 연결 개수 한도, 화면 꺼짐 중 스캔, 실제 전파 환경(거리·간섭)에서의 끊김: 가상 블루투스로는 재현하지 않았습니다.
- 실제 휴대폰끼리의 동작.

## 5. 이슈 사항 / 함정

### 5-1. Central이 끊어도 Peripheral은 모른다 (이번 환경에서 직접 확인)
Central에서 `disconnect()` + `close()`를 해도 Peripheral에는 `STATE_DISCONNECTED`가 오지 않았습니다. 구독자 수도 1명으로 남았습니다(Step 11 이후 Peripheral 화면).

![Central 이 끊은 뒤 Peripheral](docs/images/p-04-after-central-disconnect.png)

`dumpsys bluetooth_manager`를 보면 두 에뮬레이터 모두에 시스템 GATT 서버 앱 `ai.pleos.playground.service.cap`이 등록돼 있고, 그 서버가 `Connections: 1`(Central 쪽은 2)을 가지고 있었습니다. ⚠ 추정: Android 스택은 **링크를 쓰는 앱이 하나도 없을 때** LE 링크를 끊는 것으로 보입니다. 그래서 다른 앱(여기서는 차량 이미지의 시스템 서비스)이 같은 링크를 붙잡고 있으면, 우리 앱이 `close()`해도 무선 연결이 유지된 것으로 해석했습니다. 스택 소스로 확인하지는 않았습니다. Peripheral에서 서버를 닫아도 마찬가지였습니다. 블루투스를 껐다 켜야 `Connections: 0`이 되었습니다.

교훈:
- **Peripheral은 "연결 끊김 콜백"만으로 정리하면 안 됩니다.** 구독자 목록에 타임아웃을 두거나, 응용 계층에서 heartbeat를 보내거나, `BluetoothGattServer.cancelConnection(device)`로 직접 끊습니다(cancelConnection은 이번에 확인하지 않음).
- 일반 휴대폰에서도 다른 앱이나 시스템(예: 페어링된 기기의 프로필)이 같은 링크를 쓰면 같은 일이 생길 수 있습니다. 이 부분은 이번 환경 밖이라 확인하지 못했습니다.

### 5-2. 알려진 함정 (공식 문서와 커뮤니티 정리, 이번에 재현은 안 함)

| 증상 | 원인 | 해결 |
|---|---|---|
| `onConnectionStateChange(status=133)` | 원인을 알려 주지 않는 일반 오류(GATT_ERROR, 0x85). `close()`하지 않은 `BluetoothGatt`이 쌓임, 동시 연결 시도, 앞 작업이 끝나기 전 다음 작업 등 | 끊기면 항상 `close()`, 작업 큐, 재시도는 횟수를 정해서 |
| `requestMtu(185)`인데 517로 협상됨 | Android 14부터 첫 MTU 요청은 값과 상관없이 517을 요청하고, 같은 연결의 이후 요청은 무시함 | 요청값이 아니라 `onMtuChanged`의 값만 믿는다. 펌웨어가 큰 MTU를 처리하도록 |
| 알림이 안 옴 | `setCharacteristicNotification`만 하고 CCCD를 안 씀 (또는 그 반대) | 둘 다 (Step 8) |
| 광고 실패 `errorCode=1` | DATA_TOO_LARGE. 31바이트 초과 | 이름은 스캔 응답으로, 또는 확장 광고(`AdvertisingSet`, BLE 5) |
| 스캔이 아무것도 못 찾음(Android 12+) | `BLUETOOTH_SCAN` 거부, 또는 `neverForLocation`으로 비콘이 걸러짐 | 권한 확인, 위치 추정 앱이면 `ACCESS_FINE_LOCATION` |
| 스캔을 자주 껐다 켜면 결과가 안 옴 | 30초 안에 5번 넘게 시작하면 시스템이 막음. 버전에 따라 `onScanFailed(6, SCANNING_TOO_FREQUENTLY)` 없이 결과만 끊기고 logcat 경고만 남는 것으로 알려짐(⚠ 미검증) | 스캔을 너무 자주 껐다 켜지 않음 |
| 앱이 백그라운드에 가면 스캔 결과가 끊김 | 백그라운드 제한 | 필터를 건 스캔, `startScan(…, PendingIntent)`, Foreground Service(`connectedDevice` 타입) |
| 연결이 30초쯤 걸리거나 안 됨 | `autoConnect=true`는 느리게 기다리는 모드 | 즉시 연결은 `false`, 재연결 대기는 `true` |
| API 33+에서 콜백 값이 이상함 | deprecated 콜백에서 `characteristic.value`를 나중에 읽음 | 값을 인자로 받는 새 콜백 사용, 예전 콜백에서는 즉시 복사 |

### 5-3. 이 예제가 단순화한 부분 (코드 리뷰에서 나온 것, 실제 앱이라면 보완)
- `GattQueue`에 타임아웃이 없습니다. 콜백이 끝내 오지 않으면 큐가 멈춥니다.
- `onMtuChanged`는 항상 `queue.complete()`를 부릅니다. 상대가 먼저 MTU 교환을 시작하면 진행 중인 다른 작업을 끝난 것으로 처리할 수 있습니다. "큐 없이" 예제 버튼도 큐가 일하는 중에 누르면 같은 문제가 생깁니다.
- Peripheral은 긴 쓰기(Prepare Write)를 거절만 하고 `onExecuteWrite`를 구현하지 않았습니다. MTU가 23에 머문 채 20바이트보다 긴 값을 쓰면 문제가 될 수 있습니다.
- notify는 `onNotificationSent`를 기다리지 않고 구독자에게 연달아 보냅니다.
- `counter`, `message`, `gatt` 같은 필드는 Binder 스레드와 메인 스레드에서 함께 쓰지만 동기화(`@Volatile` 등)를 하지 않았습니다.
- 연결 시도 중에 `disconnect()`하면 콜백이 오지 않아 `gatt`가 남을 수 있습니다(재연결 불가).
- Android 10~11에서 기기의 위치 설정이 꺼져 있는지 확인하지 않습니다.

## 6. 면접 포인트

- **Q. BLE 연결 과정을 설명해 보세요.**
  Peripheral이 광고하고, Central이 스캔해서 `connectGatt`로 연결합니다. 그 뒤 MTU 협상 → 서비스 탐색 → 필요한 특성의 CCCD에 써서 알림 구독 → read/write 순서로 진행합니다. 모든 GATT 작업은 하나씩 직렬로 처리해야 합니다.
  - 꼬리 질문: notification과 indication의 차이는? indication은 Central이 확인 응답을 보내 전달이 보장되지만 느립니다. notification은 응답이 없습니다.
- **Q. 왜 GATT 작업 큐가 필요한가요?** Android의 `BluetoothGatt`은 진행 중인 작업이 있으면 다음 요청을 `false`로 거절합니다. 예외도 콜백도 없어서, 반환값을 확인하지 않으면 조용히 사라집니다(이 예제에서 재현).
- **Q. MTU란?** ATT 패킷 최대 크기입니다. 기본 23바이트라 값은 20바이트씩 오갑니다. 늘리면 처리량이 늘어나지만 양쪽 중 작은 값으로 정해지고, Android 14부터는 517을 요청합니다.
- **Q. Android 12 블루투스 권한 변화는?** 위치 권한 대신 `BLUETOOTH_SCAN`/`ADVERTISE`/`CONNECT` 런타임 권한으로 나뉘었고, `neverForLocation`으로 위치 권한 없이 스캔할 수 있습니다.
- **Q. `disconnect()`와 `close()`의 차이는?** `disconnect()`는 연결만 끊고 객체는 남겨 다시 `connect()`할 수 있습니다. `close()`는 클라이언트 등록을 해제합니다. 쓰지 않는 객체를 `close()`하지 않으면 등록 한도에 걸려 133 같은 오류가 납니다.

## 7. 참고
- [Bluetooth Low Energy overview](https://developer.android.com/develop/connectivity/bluetooth/ble/ble-overview)
- [Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions)
- [BluetoothGatt](https://developer.android.com/reference/android/bluetooth/BluetoothGatt) · [BluetoothGattCallback](https://developer.android.com/reference/android/bluetooth/BluetoothGattCallback) (API 33 변경 사항)
- [Behavior changes: Android 14 — MTU 517](https://developer.android.com/about/versions/14/behavior-changes-all)
- [Communicate in the background (BLE)](https://developer.android.com/develop/connectivity/bluetooth/ble/background)
- [Advanced emulator networking — Bluetooth (netsim)](https://developer.android.com/studio/run/emulator-networking-advanced)
- [Android BLE: The Ultimate Guide (Punch Through)](https://punchthrough.com/android-ble-guide/)
