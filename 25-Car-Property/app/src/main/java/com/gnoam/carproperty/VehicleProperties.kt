package com.gnoam.carproperty

import android.car.Car
import android.car.VehicleGear
import android.car.VehicleIgnitionState
import android.car.VehiclePropertyIds
import android.car.hardware.CarPropertyConfig

/**
 * 이 예제가 다루는 차량 속성 목록.
 * VehiclePropertyIds·Car.PERMISSION_* 은 컴파일 타임 상수라 JVM 단위 테스트에서도 그대로 쓸 수 있다.
 */
data class VehicleProperty(
    val id: Int,
    val label: String,
    /** 읽기에 필요한 권한. normal 은 설치 시 자동 허용, dangerous 는 런타임 요청 필요 */
    val permission: String,
)

object VehicleProperties {

    val ALL: List<VehicleProperty> = listOf(
        VehicleProperty(VehiclePropertyIds.INFO_MAKE, "제조사", Car.PERMISSION_CAR_INFO),
        VehicleProperty(VehiclePropertyIds.INFO_MODEL, "모델", Car.PERMISSION_CAR_INFO),
        VehicleProperty(VehiclePropertyIds.PERF_VEHICLE_SPEED, "차속", Car.PERMISSION_SPEED),
        VehicleProperty(VehiclePropertyIds.GEAR_SELECTION, "기어", Car.PERMISSION_POWERTRAIN),
        VehicleProperty(VehiclePropertyIds.PARKING_BRAKE_ON, "주차 브레이크", Car.PERMISSION_POWERTRAIN),
        VehicleProperty(VehiclePropertyIds.IGNITION_STATE, "시동 상태", Car.PERMISSION_POWERTRAIN),
        VehicleProperty(VehiclePropertyIds.NIGHT_MODE, "야간 모드", Car.PERMISSION_EXTERIOR_ENVIRONMENT),
        VehicleProperty(VehiclePropertyIds.EV_BATTERY_LEVEL, "배터리 잔량", Car.PERMISSION_ENERGY),
    )

    /** dangerous 등급이라 런타임에 요청해야 하는 권한 (Pleos 에뮬레이터 dumpsys 로 확인한 등급) */
    val RUNTIME_PERMISSIONS = arrayOf(Car.PERMISSION_SPEED, Car.PERMISSION_ENERGY)

    fun label(id: Int): String = ALL.firstOrNull { it.id == id }?.label ?: VehiclePropertyIds.toString(id)

    /** 값을 사람이 읽을 수 있게. 단위 변환(m/s → km/h)과 enum 이름 변환을 여기서 한다. */
    fun format(id: Int, value: Any?): String = when {
        value == null -> "(값 없음)"
        id == VehiclePropertyIds.PERF_VEHICLE_SPEED && value is Float -> "%.1f km/h".format(speedKmh(value))
        id == VehiclePropertyIds.GEAR_SELECTION && value is Int -> gearName(value)
        id == VehiclePropertyIds.IGNITION_STATE && value is Int -> ignitionName(value)
        id == VehiclePropertyIds.EV_BATTERY_LEVEL && value is Float -> "%.0f Wh".format(value)
        id == VehiclePropertyIds.PARKING_BRAKE_ON && value is Boolean -> if (value) "걸림" else "풀림"
        id == VehiclePropertyIds.NIGHT_MODE && value is Boolean -> if (value) "켜짐" else "꺼짐"
        else -> value.toString()
    }

    /** VHAL 의 차속 단위는 m/s 다. */
    fun speedKmh(metersPerSecond: Float): Float = metersPerSecond * 3.6f

    fun gearName(gear: Int): String = when (gear) {
        VehicleGear.GEAR_PARK -> "P"
        VehicleGear.GEAR_REVERSE -> "R"
        VehicleGear.GEAR_NEUTRAL -> "N"
        VehicleGear.GEAR_DRIVE -> "D"
        VehicleGear.GEAR_UNKNOWN -> "알 수 없음"
        else -> "기타(0x%x)".format(gear) // GEAR_1~9 등 수동 기어. 값은 비트 플래그라 16진수로 보여 준다
    }

    fun ignitionName(state: Int): String = when (state) {
        VehicleIgnitionState.LOCK -> "LOCK"
        VehicleIgnitionState.OFF -> "OFF"
        VehicleIgnitionState.ACC -> "ACC"
        VehicleIgnitionState.ON -> "ON"
        VehicleIgnitionState.START -> "START"
        else -> "UNDEFINED($state)"
    }

    fun changeModeName(mode: Int): String = when (mode) {
        CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC -> "STATIC"
        CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE -> "ON_CHANGE"
        CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS -> "CONTINUOUS"
        else -> "UNKNOWN($mode)"
    }

    /**
     * 구독 주기(Hz) 결정.
     * - STATIC: 값이 바뀌지 않으므로 구독하지 않는다 → null
     * - ON_CHANGE: 값이 바뀔 때만 오므로 주기는 의미 없음 → 0
     * - CONTINUOUS: 원하는 주기를 속성이 허용하는 [min, max] 안으로 맞춘다
     */
    fun subscribeRate(changeMode: Int, wantedHz: Float, minHz: Float, maxHz: Float): Float? = when (changeMode) {
        CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC -> null
        CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS -> wantedHz.coerceIn(minHz, maxOf(minHz, maxHz))
        else -> 0f
    }
}
