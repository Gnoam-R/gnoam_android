package com.gnoam.carproperty

import android.car.Car
import android.car.hardware.CarPropertyValue
import android.car.hardware.property.CarPropertyManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * Car API 로 차량 속성(VHAL property)을 읽고 구독한다.
 *
 * 흐름: Car.createCar → CarPropertyManager → getCarPropertyConfig / getProperty / registerCallback
 */
class MainActivity : AppCompatActivity() {

    private lateinit var tvState: TextView
    private lateinit var tvValues: TextView
    private lateinit var tvLog: TextView

    private var car: Car? = null
    private var propertyManager: CarPropertyManager? = null
    private var subscribed = false

    /** 속성 ID → 화면에 보일 한 줄. 콜백은 메인 스레드로 오므로 동기화하지 않는다. */
    private val rows = linkedMapOf<Int, String>()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            log("권한 결과: " + result.entries.joinToString { "${it.key.substringAfterLast('.')}=${it.value}" })
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tvState = findViewById(R.id.tv_state)
        tvValues = findViewById(R.id.tv_values)
        tvLog = findViewById(R.id.tv_log)

        findViewById<Button>(R.id.bt_connect).setOnClickListener { connectCar() }
        findViewById<Button>(R.id.bt_configs).setOnClickListener { showConfigs() }
        findViewById<Button>(R.id.bt_read).setOnClickListener { readAll() }
        findViewById<Button>(R.id.bt_permission).setOnClickListener { requestRuntimePermissions() }
        findViewById<Button>(R.id.bt_subscribe).setOnClickListener { subscribe() }
        findViewById<Button>(R.id.bt_unsubscribe).setOnClickListener { unsubscribe() }

        // Car API 는 Automotive 기기에만 있다. 폰에서 Car 클래스를 건드리면 NoClassDefFoundError 가 난다.
        // (폰에서 이 확인이 실제로 크래시를 막는지는 검증하지 못함. Play 는 uses-feature 로 설치 자체를 막는다)
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)) {
            tvState.text = "Automotive 기기가 아닙니다"
        }
        VehicleProperties.ALL.forEach { rows[it.id] = row(it.label, "-") }
        renderRows()
    }

    override fun onDestroy() {
        unsubscribe()
        car?.disconnect() // Car 서비스와의 연결 해제. 하지 않으면 ServiceConnection 이 새어 나간다
        car = null
        super.onDestroy()
    }

    // ── 1. 연결 ──────────────────────────────────────────────────────

    private fun connectCar() {
        if (car != null) { log("이미 연결됨"); return }
        val start = SystemClock.elapsedRealtime()
        // 리스너 버전: Car 서비스가 죽었다 살아나도 ready=true 로 다시 불린다. 그때 매니저를 다시 얻어야 한다.
        car = Car.createCar(this, null, Car.CAR_WAIT_TIMEOUT_DO_NOT_WAIT) { c, ready ->
            if (ready) {
                propertyManager = c.getCarManager(Car.PROPERTY_SERVICE) as CarPropertyManager
                tvState.text = "Car 연결됨"
                log("Car 서비스 준비됨 (${SystemClock.elapsedRealtime() - start}ms)")
            } else {
                propertyManager = null
                subscribed = false
                tvState.text = "Car 서비스 끊김"
                log("Car 서비스 연결 끊김 (car_service 재시작 등)")
            }
        }
    }

    private fun requireManager(): CarPropertyManager? =
        propertyManager ?: run { log("먼저 Car 에 연결하세요"); null }

    // ── 2. 속성 정보 ──────────────────────────────────────────────────

    private fun showConfigs() {
        val pm = requireManager() ?: return
        // getPropertyList(): "이 앱이 읽을 권한이 있는" 지원 속성만 돌려준다
        log("이 앱이 접근 가능한 속성 ${pm.propertyList.size}개")
        for (p in VehicleProperties.ALL) {
            val config = pm.getCarPropertyConfig(p.id)
            val text = if (config == null) {
                "config 없음 (미지원 또는 권한 없음: ${p.permission.substringAfterLast('.')})"
            } else {
                "${VehicleProperties.changeModeName(config.changeMode)} " +
                    "type=${config.propertyType.simpleName} areas=${config.areaIds.size} " +
                    (if (config.changeMode == android.car.hardware.CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS)
                        "rate=${config.minSampleRate}~${config.maxSampleRate}Hz" else "")
            }
            log("[${p.label}] $text")
        }
    }

    // ── 3. 한 번 읽기 ─────────────────────────────────────────────────

    private fun readAll() {
        val pm = requireManager() ?: return
        for (p in VehicleProperties.ALL) {
            val text = try {
                // 전역(global) 속성의 areaId 는 0. 좌석·문처럼 영역이 있는 속성은 config.areaIds 중 하나를 넘긴다
                // config 가 없으면 0(전역)으로 시도. 이 예제 속성은 모두 전역이라 맞지만, 영역 속성이라면 틀린 값이다
                val areaId = pm.getCarPropertyConfig(p.id)?.areaIds?.firstOrNull() ?: 0
                val value: CarPropertyValue<Any> = pm.getProperty(p.id, areaId)
                describe(value)
            } catch (e: SecurityException) {
                "권한 없음 (${p.permission.substringAfterLast('.')})"
            } catch (e: IllegalArgumentException) {
                "이 차량은 지원하지 않음"
            } catch (e: RuntimeException) {
                // API 33+: PropertyNotAvailableException 등 (값을 지금 읽을 수 없음).
                // 그 이전 버전은 예외 대신 null 이나 UNAVAILABLE 상태 값을 돌려줄 수 있다
                "읽기 실패: ${e.javaClass.simpleName}"
            }
            rows[p.id] = row(p.label, text)
        }
        renderRows()
        log("getProperty 로 ${VehicleProperties.ALL.size}개 읽음")
    }

    // ── 4. 런타임 권한 ────────────────────────────────────────────────

    private fun requestRuntimePermissions() {
        val missing = VehicleProperties.RUNTIME_PERMISSIONS.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) log("dangerous 권한이 이미 모두 허용됨") else permissionLauncher.launch(missing.toTypedArray())
    }

    // ── 5·6. 구독 ────────────────────────────────────────────────────

    // lazy: Activity 가 만들어질 때 Car 타입(인터페이스)을 바로 건드리지 않도록 처음 쓸 때 만든다.
    private val callback by lazy { object : CarPropertyManager.CarPropertyEventCallback {
        override fun onChangeEvent(value: CarPropertyValue<*>) {
            val label = VehicleProperties.label(value.propertyId)
            rows[value.propertyId] = row(label, describe(value) + "  (event)")
            renderRows()
            log("event ← $label = ${VehicleProperties.format(value.propertyId, value.value)}")
        }

        override fun onErrorEvent(propertyId: Int, areaId: Int) {
            log("error ← ${VehicleProperties.label(propertyId)} area=$areaId")
        }
    } }

    private fun subscribe() {
        val pm = requireManager() ?: return
        if (subscribed) { log("이미 구독 중"); return }
        var anyOk = false
        for (p in VehicleProperties.ALL) {
            val config = pm.getCarPropertyConfig(p.id)
            if (config == null) { log("[${p.label}] 구독 건너뜀: config 없음"); continue }
            val rate = VehicleProperties.subscribeRate(config.changeMode, 1f, config.minSampleRate, config.maxSampleRate)
            if (rate == null) { log("[${p.label}] STATIC 이라 구독하지 않음"); continue }
            // Android 15 부터는 subscribePropertyEvents 를 권장한다. 이 기기는 Android 14 라 registerCallback 을 쓴다.
            @Suppress("DEPRECATION")
            val ok = try {
                pm.registerCallback(callback, p.id, rate)
            } catch (e: SecurityException) {
                log("[${p.label}] 구독 거부: 권한 없음"); false
            }
            log("[${p.label}] registerCallback rate=${rate}Hz → $ok")
            anyOk = anyOk || ok
        }
        subscribed = anyOk // 하나도 등록 못 했으면 다시 누를 수 있게
    }

    private fun unsubscribe() {
        val pm = propertyManager ?: return
        if (!subscribed) return
        @Suppress("DEPRECATION")
        pm.unregisterCallback(callback) // 콜백을 등록한 모든 속성에서 해제
        subscribed = false
        log("구독 해제")
    }

    // ── 화면 ─────────────────────────────────────────────────────────

    private fun describe(value: CarPropertyValue<*>): String {
        @Suppress("DEPRECATION") // getStatus(): Android 14 에서 deprecated (값이 없으면 getProperty 가 예외를 던진다)
        val status = when (value.status) {
            CarPropertyValue.STATUS_AVAILABLE -> ""
            CarPropertyValue.STATUS_UNAVAILABLE -> " [UNAVAILABLE]"
            else -> " [ERROR]"
        }
        return VehicleProperties.format(value.propertyId, value.value) + status
    }

    private fun row(label: String, text: String) = "%-8s %s".format(label, text)

    private fun renderRows() {
        tvValues.text = rows.values.joinToString("\n")
    }

    private fun log(text: String) {
        Log.d(TAG, text)
        tvLog.text = "$text\n${tvLog.text}" // 최신 줄이 위로 오게
    }

    companion object {
        private const val TAG = "CarProperty"
    }
}
