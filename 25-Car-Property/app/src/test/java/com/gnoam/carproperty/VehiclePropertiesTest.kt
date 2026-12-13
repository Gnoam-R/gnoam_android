package com.gnoam.carproperty

import android.car.VehicleGear
import android.car.VehiclePropertyIds
import android.car.hardware.CarPropertyConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VehiclePropertiesTest {

    @Test
    fun `차속은 m_s 를 km_h 로 바꿔 보여 준다`() {
        assertEquals(36f, VehicleProperties.speedKmh(10f), 0.001f)
        assertEquals("36.0 km/h", VehicleProperties.format(VehiclePropertyIds.PERF_VEHICLE_SPEED, 10f))
    }

    @Test
    fun `기어 값은 P R N D 로, 모르는 값은 16진수로`() {
        assertEquals("P", VehicleProperties.gearName(VehicleGear.GEAR_PARK))
        assertEquals("D", VehicleProperties.gearName(VehicleGear.GEAR_DRIVE))
        assertEquals("기타(0x10)", VehicleProperties.gearName(VehicleGear.GEAR_FIRST))
    }

    @Test
    fun `구독 주기 - STATIC 은 구독 안 함, ON_CHANGE 는 0, CONTINUOUS 는 범위 안으로`() {
        val static = CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_STATIC
        val onChange = CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_ONCHANGE
        val continuous = CarPropertyConfig.VEHICLE_PROPERTY_CHANGE_MODE_CONTINUOUS

        assertNull(VehicleProperties.subscribeRate(static, 5f, 1f, 10f))
        assertEquals(0f, VehicleProperties.subscribeRate(onChange, 5f, 1f, 10f))
        assertEquals(5f, VehicleProperties.subscribeRate(continuous, 5f, 1f, 10f))
        assertEquals(10f, VehicleProperties.subscribeRate(continuous, 100f, 1f, 10f))
        assertEquals(1f, VehicleProperties.subscribeRate(continuous, 0f, 1f, 10f))
    }

    @Test
    fun `값이 없거나 모르는 타입이면 그대로 문자열로`() {
        assertEquals("(값 없음)", VehicleProperties.format(VehiclePropertyIds.GEAR_SELECTION, null))
        assertEquals("Toyota", VehicleProperties.format(VehiclePropertyIds.INFO_MAKE, "Toyota"))
        assertEquals("걸림", VehicleProperties.format(VehiclePropertyIds.PARKING_BRAKE_ON, true))
    }
}
