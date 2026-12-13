package com.gnoam.ble.peripheral

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.ParcelUuid
import android.util.Log
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.gnoam.ble.common.BleProtocol
import java.util.Collections

/**
 * Peripheral(주변기기) 역할: GATT 서버를 열고, 서비스 UUID 를 광고해 Central 이 찾게 한다.
 *
 * 모든 Bluetooth 호출은 권한을 확인한 뒤에만 하므로 MissingPermission lint 는 클래스 단위로 끈다.
 */
@SuppressLint("MissingPermission")
class MainActivity : AppCompatActivity() {

    private lateinit var tvState: TextView
    private lateinit var tvValues: TextView
    private lateinit var tvLog: TextView

    private val bluetoothManager by lazy { getSystemService(BluetoothManager::class.java) }
    private var gattServer: BluetoothGattServer? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var counterCharacteristic: BluetoothGattCharacteristic? = null

    private var counter = 0
    private var message = ""

    /** CCCD 에 "알림 켜기"를 쓴 Central 만 notify 대상. 콜백은 Binder 스레드에서 오므로 동기화한다. */
    private val subscribers: MutableSet<BluetoothDevice> = Collections.synchronizedSet(mutableSetOf())

    private val requiredPermissions: Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            emptyArray() // Android 11 이하는 BLUETOOTH, BLUETOOTH_ADMIN (설치 시 권한) 으로 충분
        }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.all { it }) startServer() else log("권한 거부: $result")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tvState = findViewById(R.id.tv_state)
        tvValues = findViewById(R.id.tv_values)
        tvLog = findViewById(R.id.tv_log)

        findViewById<Button>(R.id.bt_start).setOnClickListener { ensurePermissionsThenStart() }
        findViewById<Button>(R.id.bt_notify).setOnClickListener { incrementAndNotify() }
        findViewById<Button>(R.id.bt_stop).setOnClickListener { stopServer() }
    }

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }

    private fun ensurePermissionsThenStart() {
        val missing = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) startServer() else permissionLauncher.launch(missing.toTypedArray())
    }

    // ── 1. GATT 서버 + 광고 ─────────────────────────────────────────────

    private fun startServer() {
        val adapter = bluetoothManager.adapter
        if (adapter == null || !adapter.isEnabled) {
            log("블루투스가 꺼져 있습니다")
            return
        }
        if (gattServer != null) {
            log("이미 실행 중")
            return
        }
        // 광고를 지원하지 않는 기기(또는 컨트롤러)에서는 null 이 온다
        advertiser = adapter.bluetoothLeAdvertiser ?: run {
            log("이 기기는 BLE 광고(Peripheral 역할)를 지원하지 않습니다")
            return
        }

        gattServer = bluetoothManager.openGattServer(this, serverCallback)
        gattServer?.addService(buildService()) // → onServiceAdded 에서 광고 시작
        log("GATT 서버 열림, 서비스 추가 요청")
    }

    private fun buildService(): BluetoothGattService {
        val service = BluetoothGattService(BleProtocol.SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)

        val counterChar = BluetoothGattCharacteristic(
            BleProtocol.COUNTER_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        // notify 를 지원하는 특성에는 CCCD 가 있어야 Central 이 구독할 수 있다
        counterChar.addDescriptor(
            BluetoothGattDescriptor(
                BleProtocol.CCCD_UUID,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
            )
        )
        counterCharacteristic = counterChar

        val messageChar = BluetoothGattCharacteristic(
            BleProtocol.MESSAGE_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_WRITE,
            BluetoothGattCharacteristic.PERMISSION_READ or BluetoothGattCharacteristic.PERMISSION_WRITE,
        )

        service.addCharacteristic(counterChar)
        service.addCharacteristic(messageChar)
        return service
    }

    private fun startAdvertising() {
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true) // false 면 Central 이 연결할 수 없다(비콘용)
            .build()
        // 레거시 광고 패킷은 31바이트. flags(3) + 128비트 UUID(18) = 21바이트라 이름까지 넣으면 넘칠 수 있다.
        val data = AdvertiseData.Builder()
            .addServiceUuid(ParcelUuid(BleProtocol.SERVICE_UUID))
            .setIncludeDeviceName(false)
            .build()
        // 이름은 스캔 응답(scan response)에 따로 싣는다. 스캔 응답도 31바이트 한도가 따로 있다.
        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(true)
            .build()
        advertiser?.startAdvertising(settings, data, scanResponse, advertiseCallback)
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
            log("광고 시작 (connectable=${settingsInEffect.isConnectable})")
            setState("광고 중 — Central 에서 스캔하세요")
        }

        override fun onStartFailure(errorCode: Int) {
            // 1=DATA_TOO_LARGE, 2=TOO_MANY_ADVERTISERS, 3=ALREADY_STARTED, 4=INTERNAL_ERROR, 5=FEATURE_UNSUPPORTED
            log("광고 실패 errorCode=$errorCode")
            setState("광고 실패 ($errorCode)")
        }
    }

    // ── GATT 서버 콜백 (Binder 스레드에서 호출됨) ──────────────────────────

    private val serverCallback = object : BluetoothGattServerCallback() {

        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            log("onServiceAdded status=$status uuid=${service.uuid.toString().take(8)}…")
            if (status == BluetoothGatt.GATT_SUCCESS) runOnUiThread { startAdvertising() }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> log("연결됨: ${device.address}")
                BluetoothProfile.STATE_DISCONNECTED -> {
                    subscribers.remove(device)
                    log("연결 끊김: ${device.address} (status=$status)")
                }
            }
            updateValues()
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            log("MTU 협상됨: $mtu (한 번에 ${mtu - 3}바이트)")
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice, requestId: Int, offset: Int, characteristic: BluetoothGattCharacteristic,
        ) {
            val value = when (characteristic.uuid) {
                BleProtocol.COUNTER_UUID -> BleProtocol.encodeCounter(counter)
                BleProtocol.MESSAGE_UUID -> BleProtocol.encodeMessage(message)
                else -> null
            }
            // 서버는 "모든" 요청에 sendResponse 해야 한다. 빠뜨리면 Central 은 약 30초 뒤 타임아웃으로 끊긴다.
            if (value == null) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, 0, null)
                return
            }
            val part = BleProtocol.slice(value, offset)
            if (part == null) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
            } else {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, part)
            }
            log("read 요청 ${name(characteristic)} offset=$offset → ${part?.size ?: "INVALID_OFFSET"}바이트")
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray,
        ) {
            val status = when {
                characteristic.uuid != BleProtocol.MESSAGE_UUID -> BluetoothGatt.GATT_WRITE_NOT_PERMITTED
                // MTU-3 보다 긴 값은 Prepare Write(긴 쓰기)로 쪼개 온다. 이 예제는 지원하지 않는다고 응답한다.
                preparedWrite || offset != 0 -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                else -> {
                    message = BleProtocol.decodeMessage(value)
                    BluetoothGatt.GATT_SUCCESS
                }
            }
            // Write Request(응답 필요)일 때만 응답한다. Write Command(WRITE_TYPE_NO_RESPONSE)는 응답하지 않는다.
            if (responseNeeded) gattServer?.sendResponse(device, requestId, status, offset, null)
            log("write 요청 ${name(characteristic)} ${value.size}바이트 → status=$status \"$message\"")
            updateValues()
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray,
        ) {
            var status = BluetoothGatt.GATT_SUCCESS
            if (descriptor.uuid == BleProtocol.CCCD_UUID) {
                when {
                    value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) -> subscribers.add(device)
                    value.contentEquals(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE) -> subscribers.remove(device)
                    else -> status = BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED // indicate(02 00)는 지원 안 함
                }
                log("CCCD 쓰기 ${value.toHex()} → 구독자 ${subscribers.size}명")
            } else {
                status = BluetoothGatt.GATT_WRITE_NOT_PERMITTED
            }
            if (responseNeeded) gattServer?.sendResponse(device, requestId, status, offset, null)
            updateValues()
        }

        override fun onDescriptorReadRequest(
            device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor,
        ) {
            val value = if (device in subscribers) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, value)
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            // 다음 notify 는 이 콜백을 받은 뒤에 보내야 한다(연달아 보내면 일부가 실패한다).
            log("notify 전송 완료 → ${device.address} status=$status")
        }
    }

    // ── 2. notify ────────────────────────────────────────────────────

    private fun incrementAndNotify() {
        val server = gattServer
        val characteristic = counterCharacteristic
        if (server == null || characteristic == null) {
            log("먼저 서버를 여세요")
            return
        }
        counter++
        val value = BleProtocol.encodeCounter(counter)
        val targets = synchronized(subscribers) { subscribers.toList() }
        for (device in targets) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // API 33+: 값을 인자로 넘긴다. 반환값은 BluetoothStatusCodes
                val result = server.notifyCharacteristicChanged(device, characteristic, false, value)
                log("notify counter=$counter → ${device.address} (result=$result)")
            } else {
                @Suppress("DEPRECATION")
                characteristic.value = value
                @Suppress("DEPRECATION")
                val ok = server.notifyCharacteristicChanged(device, characteristic, false)
                log("notify counter=$counter → ${device.address} (ok=$ok)")
            }
        }
        if (targets.isEmpty()) log("counter=$counter (구독자가 없어 notify 안 함)")
        updateValues()
    }

    // ── 3. 정리 ──────────────────────────────────────────────────────

    private fun stopServer() {
        if (gattServer == null) return
        advertiser?.stopAdvertising(advertiseCallback)
        gattServer?.close()
        gattServer = null
        advertiser = null
        subscribers.clear()
        log("광고 중지, 서버 닫힘")
        setState("중지됨")
        updateValues()
    }

    // ── 화면 ─────────────────────────────────────────────────────────

    private fun name(c: BluetoothGattCharacteristic) = when (c.uuid) {
        BleProtocol.COUNTER_UUID -> "Counter"
        BleProtocol.MESSAGE_UUID -> "Message"
        else -> c.uuid.toString()
    }

    private fun ByteArray.toHex() = joinToString(" ") { "%02X".format(it) }

    private fun setState(text: String) = runOnUiThread { tvState.text = text }

    private fun updateValues() = runOnUiThread {
        tvValues.text = "counter=$counter / message=${message.ifEmpty { "(없음)" }} / 구독자 ${subscribers.size}명"
    }

    private fun log(text: String) {
        Log.d(TAG, text)
        runOnUiThread { tvLog.text = "$text\n${tvLog.text}" } // 최신 줄이 위로 오게
    }

    companion object {
        private const val TAG = "BlePeripheral"
    }
}
