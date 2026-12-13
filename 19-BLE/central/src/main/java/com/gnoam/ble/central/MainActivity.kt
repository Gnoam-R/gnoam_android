package com.gnoam.ble.central

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.gnoam.ble.common.BleProtocol

/**
 * Central(중심기기) 역할: 서비스 UUID 로 스캔 → 연결 → MTU → 서비스 탐색 → 알림 구독 → read/write.
 *
 * 모든 Bluetooth 호출은 권한을 확인한 뒤에만 하므로 MissingPermission lint 는 클래스 단위로 끈다.
 */
@SuppressLint("MissingPermission")
class MainActivity : AppCompatActivity() {

    private lateinit var tvState: TextView
    private lateinit var tvCounter: TextView
    private lateinit var tvLog: TextView
    private lateinit var etMessage: EditText

    private val bluetoothManager by lazy { getSystemService(BluetoothManager::class.java) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val queue = GattQueue { log(it) }

    private var scanning = false
    private var foundDevice: BluetoothDevice? = null
    private var gatt: BluetoothGatt? = null

    private val requiredPermissions: Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION) // Android 10~11 스캔에 필요
        }

    private var afterPermission: (() -> Unit)? = null
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.all { it }) afterPermission?.invoke() else log("권한 거부: $result")
            afterPermission = null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tvState = findViewById(R.id.tv_state)
        tvCounter = findViewById(R.id.tv_counter)
        tvLog = findViewById(R.id.tv_log)
        etMessage = findViewById(R.id.et_message)

        findViewById<Button>(R.id.bt_scan).setOnClickListener { withPermissions { startScan() } }
        findViewById<Button>(R.id.bt_connect).setOnClickListener { withPermissions { connect() } }
        findViewById<Button>(R.id.bt_read).setOnClickListener { readBoth() }
        findViewById<Button>(R.id.bt_read_no_queue).setOnClickListener { readBothWithoutQueue() }
        findViewById<Button>(R.id.bt_write).setOnClickListener { writeMessage(etMessage.text.toString()) }
        findViewById<Button>(R.id.bt_disconnect).setOnClickListener { disconnect() }
    }

    override fun onDestroy() {
        stopScan()
        gatt?.close() // close 하지 않으면 클라이언트 슬롯이 남아 다음 연결이 133 으로 실패하기 쉽다
        gatt = null
        super.onDestroy()
    }

    private fun withPermissions(action: () -> Unit) {
        val missing = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            action()
        } else {
            afterPermission = action
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    // ── 1. 스캔 ──────────────────────────────────────────────────────

    private fun startScan() {
        val adapter = bluetoothManager.adapter
        if (adapter == null || !adapter.isEnabled) {
            log("블루투스가 꺼져 있습니다")
            return
        }
        if (scanning) return
        val scanner = adapter.bluetoothLeScanner ?: return
        // 필터 없이 스캔하면 주변 기기를 모두 받고, 화면이 꺼지면 결과가 오지 않는다. 서비스 UUID 로 거른다.
        val filters = listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(BleProtocol.SERVICE_UUID)).build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        foundDevice = null
        scanner.startScan(filters, settings, scanCallback)
        scanning = true
        setState("스캔 중… (10초)")
        log("스캔 시작 (필터: 서비스 UUID ${BleProtocol.SERVICE_UUID.toString().take(8)}…)")
        // 스캔은 배터리를 많이 쓴다. 반드시 멈춘다. (30초 안에 5번 넘게 시작하면 시스템이 막는다)
        mainHandler.postDelayed({ stopScan() }, SCAN_PERIOD_MS)
    }

    private fun stopScan() {
        if (!scanning) return
        bluetoothManager.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        scanning = false
        mainHandler.removeCallbacksAndMessages(null)
        setState(if (foundDevice != null) "스캔 완료 — 연결하세요" else "스캔 완료 — 찾지 못함")
        log("스캔 중지")
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (foundDevice?.address == result.device.address) return // 같은 기기의 반복 광고는 무시
            foundDevice = result.device
            val name = result.scanRecord?.deviceName ?: "(이름 없음)"
            log("발견: $name ${result.device.address} RSSI=${result.rssi}dBm")
            stopScan() // 하나 찾으면 충분
        }

        override fun onScanFailed(errorCode: Int) {
            // 1=ALREADY_STARTED, 2=APPLICATION_REGISTRATION_FAILED, 3=INTERNAL_ERROR, 4=FEATURE_UNSUPPORTED, 6=SCANNING_TOO_FREQUENTLY
            log("스캔 실패 errorCode=$errorCode")
            scanning = false
            setState("스캔 실패 ($errorCode)")
        }
    }

    // ── 2. 연결 ──────────────────────────────────────────────────────

    private fun connect() {
        val device = foundDevice ?: run { log("먼저 스캔하세요"); return }
        if (gatt != null) { log("이미 연결(시도) 중"); return }
        setState("연결 중…")
        // autoConnect=false: 지금 바로 연결 시도(약 30초 타임아웃). TRANSPORT_LE: 듀얼 모드 기기에서 Classic 으로 붙지 않게.
        gatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun disconnect() {
        val g = gatt ?: return
        log("disconnect 요청")
        g.disconnect() // → onConnectionStateChange(DISCONNECTED) 에서 close()
    }

    // ── GATT 콜백 (Binder 스레드에서 호출됨) ──────────────────────────────

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                // 133(0x85, GATT_ERROR) 등. 원인을 알려 주지 않는 일반 오류다. close 하고 처음부터 다시.
                log("연결 오류 status=$status newState=$newState → close")
                closeGatt(g)
                return
            }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    log("연결됨 → MTU 요청, 서비스 탐색을 큐에 넣음")
                    setState("연결됨 (설정 중)")
                    // Android 14+ 는 요청값과 상관없이 517 을 요청한다. 결과는 onMtuChanged 의 값만 믿는다.
                    queue.enqueue("requestMtu") { g.requestMtu(517) }
                    queue.enqueue("discoverServices") { g.discoverServices() }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    log("연결 끊김")
                    closeGatt(g)
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            log("MTU=$mtu status=$status (한 번에 ${mtu - 3}바이트)")
            queue.complete()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val service = g.getService(BleProtocol.SERVICE_UUID)
            log("서비스 탐색 status=$status → ${if (service != null) "서비스 찾음 (특성 ${service.characteristics.size}개)" else "서비스 없음"}")
            val counter = service?.getCharacteristic(BleProtocol.COUNTER_UUID)
            if (counter != null) enableNotification(g, counter)
            queue.complete()
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            log("CCCD 쓰기 status=$status → counter 알림 구독")
            setState("연결됨 — 준비 완료")
            queue.complete()
        }

        // API 33+: 값이 인자로 온다
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            handleRead(c, value, status)
        }

        // API 32 이하에서만 호출된다 (33+ 에서는 위 메서드가 대신 호출됨)
        @Deprecated("API 33 에서 deprecated")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            handleRead(c, c.value ?: byteArrayOf(), status)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            log("message 쓰기 완료 status=$status")
            queue.complete()
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            handleNotification(c, value)
        }

        @Deprecated("API 33 에서 deprecated")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            // c.value 는 다음 알림이 오면 덮어써질 수 있다. 바로 복사한다.
            @Suppress("DEPRECATION")
            handleNotification(c, c.value?.copyOf() ?: byteArrayOf())
        }
    }

    private fun handleRead(c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
        when (c.uuid) {
            BleProtocol.COUNTER_UUID -> {
                val n = BleProtocol.decodeCounter(value)
                log("read counter status=$status → $n")
                setCounter("counter: $n (read)")
            }
            BleProtocol.MESSAGE_UUID -> log("read message status=$status → \"${BleProtocol.decodeMessage(value)}\"")
        }
        queue.complete()
    }

    private fun handleNotification(c: BluetoothGattCharacteristic, value: ByteArray) {
        if (c.uuid != BleProtocol.COUNTER_UUID) return
        val n = BleProtocol.decodeCounter(value)
        log("notify ← counter=$n")
        setCounter("counter: $n (notify)")
    }

    // ── 3·4. 큐로 read / write ───────────────────────────────────────────

    private fun characteristic(uuid: java.util.UUID): BluetoothGattCharacteristic? =
        gatt?.getService(BleProtocol.SERVICE_UUID)?.getCharacteristic(uuid)

    private fun enableNotification(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
        // 1) 로컬 스택에 "이 특성의 알림을 앱으로 넘겨 달라"고 등록 (원격으로는 아무것도 안 보냄)
        g.setCharacteristicNotification(c, true)
        // 2) 원격 CCCD 에 01 00 을 써야 Peripheral 이 실제로 알림을 보낸다
        val cccd = c.getDescriptor(BleProtocol.CCCD_UUID) ?: return
        queue.enqueue("CCCD 쓰기") {
            val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = value
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
        }
    }

    private fun readBoth() {
        val g = gatt ?: run { log("먼저 연결하세요"); return }
        val counter = characteristic(BleProtocol.COUNTER_UUID)
        val message = characteristic(BleProtocol.MESSAGE_UUID)
        if (counter == null || message == null) { log("서비스 탐색이 아직 안 끝났습니다"); return }
        // 큐 없이 연달아 readCharacteristic 을 두 번 부르면 두 번째는 false (앞 작업이 진행 중)
        queue.enqueue("read counter") { g.readCharacteristic(counter) }
        queue.enqueue("read message") { g.readCharacteristic(message) }
    }

    /** (실패 예제) 큐 없이 바로 두 번 호출한다. 두 번째 호출의 반환값을 본다. */
    private fun readBothWithoutQueue() {
        val g = gatt ?: run { log("먼저 연결하세요"); return }
        val counter = characteristic(BleProtocol.COUNTER_UUID) ?: return
        val message = characteristic(BleProtocol.MESSAGE_UUID) ?: return
        val first = g.readCharacteristic(counter)
        val second = g.readCharacteristic(message)
        log("큐 없이: read counter → $first, 바로 이어서 read message → $second")
        // 첫 번째 결과는 onCharacteristicRead 로 온다. 그때 부르는 queue.complete() 는 큐가 비어 있으면 아무 일도 하지 않는다.
    }

    private fun writeMessage(text: String) {
        val g = gatt ?: run { log("먼저 연결하세요"); return }
        val c = characteristic(BleProtocol.MESSAGE_UUID) ?: run { log("서비스 탐색이 아직 안 끝났습니다"); return }
        val bytes = BleProtocol.encodeMessage(text)
        queue.enqueue("write message") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(c, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                    BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION")
                c.value = bytes
                @Suppress("DEPRECATION")
                g.writeCharacteristic(c)
            }
        }
    }

    // ── 5. 정리 ──────────────────────────────────────────────────────

    private fun closeGatt(g: BluetoothGatt) {
        queue.clear()
        g.close()
        if (gatt == g) gatt = null
        setState("연결 안 됨")
    }

    // ── 화면 ─────────────────────────────────────────────────────────

    private fun setState(text: String) = runOnUiThread { tvState.text = text }

    private fun setCounter(text: String) = runOnUiThread { tvCounter.text = text }

    private fun log(text: String) {
        Log.d(TAG, text)
        runOnUiThread { tvLog.text = "$text\n${tvLog.text}" } // 최신 줄이 위로 오게
    }

    companion object {
        private const val TAG = "BleCentral"
        private const val SCAN_PERIOD_MS = 10_000L
    }
}
