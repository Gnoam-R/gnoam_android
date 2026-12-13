package com.gnoam.ble.common

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BleProtocolTest {

    @Test
    fun `counter 는 little-endian 4바이트로 왕복한다`() {
        for (v in listOf(0, 1, 255, 256, 0x12345678, -1, Int.MAX_VALUE, Int.MIN_VALUE)) {
            assertEquals(v, BleProtocol.decodeCounter(BleProtocol.encodeCounter(v)))
        }
        assertArrayEquals(byteArrayOf(0x78, 0x56, 0x34, 0x12), BleProtocol.encodeCounter(0x12345678))
    }

    @Test
    fun `4바이트가 아닌 counter 값은 null`() {
        assertNull(BleProtocol.decodeCounter(null))
        assertNull(BleProtocol.decodeCounter(byteArrayOf(1, 2, 3)))
        assertNull(BleProtocol.decodeCounter(byteArrayOf(1, 2, 3, 4, 5)))
    }

    @Test
    fun `message 는 512바이트를 넘지 않게 문자 단위로 자른다`() {
        val korean = "가".repeat(200) // UTF-8 로 600바이트
        val encoded = BleProtocol.encodeMessage(korean)
        assertEquals(510, encoded.size) // 3바이트 문자 170개. 171번째는 513이 되므로 넣지 않음
        assertEquals("가".repeat(170), BleProtocol.decodeMessage(encoded))
    }

    @Test
    fun `이모지(서로게이트 쌍)도 512바이트를 넘지 않고 반쪽으로 잘리지 않는다`() {
        val emoji = "😀".repeat(200) // UTF-8 로 800바이트, 한 글자 4바이트
        val encoded = BleProtocol.encodeMessage(emoji)
        assertEquals(512, encoded.size) // 128개
        assertEquals("😀".repeat(128), BleProtocol.decodeMessage(encoded))

        val mixed = "a" + "😀".repeat(128) // 1 + 512 → 마지막 이모지는 들어가지 않음
        assertEquals("a" + "😀".repeat(127), BleProtocol.decodeMessage(BleProtocol.encodeMessage(mixed)))
    }

    @Test
    fun `slice 는 offset 부터 끝까지, 범위를 넘으면 null`() {
        val value = byteArrayOf(1, 2, 3, 4, 5)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), BleProtocol.slice(value, 0))
        assertArrayEquals(byteArrayOf(4, 5), BleProtocol.slice(value, 3))
        assertArrayEquals(byteArrayOf(), BleProtocol.slice(value, 5))
        assertNull(BleProtocol.slice(value, 6))
        assertNull(BleProtocol.slice(value, -1))
    }
}
