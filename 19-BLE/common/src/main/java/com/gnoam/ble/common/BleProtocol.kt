package com.gnoam.ble.common

import java.util.UUID

/**
 * Peripheral 과 Central 이 함께 쓰는 GATT "계약".
 *
 * Service  8d5c0001-…  (primary)
 * ├─ Counter 8d5c0002-…  READ | NOTIFY   값: Int 4바이트 little-endian
 * │   └─ CCCD 0x2902                      Central 이 01 00 을 쓰면 알림 구독
 * └─ Message 8d5c0003-…  READ | WRITE    값: UTF-8 문자열
 *
 * 표준(SIG) 16비트 UUID 가 아닌 자체 서비스는 128비트 UUID 를 직접 정한다.
 */
object BleProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("8d5c0001-6a2f-4b8e-9f3c-1b2a3c4d5e6f")
    val COUNTER_UUID: UUID = UUID.fromString("8d5c0002-6a2f-4b8e-9f3c-1b2a3c4d5e6f")
    val MESSAGE_UUID: UUID = UUID.fromString("8d5c0003-6a2f-4b8e-9f3c-1b2a3c4d5e6f")

    /** Client Characteristic Configuration Descriptor. 알림(notify)을 켜고 끄는 표준 디스크립터. */
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    /** ATT 속성 값의 최대 길이 (Core Spec Vol 3 Part F 3.2.9). */
    const val MAX_ATTRIBUTE_LENGTH = 512

    /** 기본 ATT MTU. MTU 를 협상하기 전에는 한 번에 MTU-3 = 20 바이트만 오간다. */
    const val DEFAULT_MTU = 23

    fun encodeCounter(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        (value shr 8 and 0xFF).toByte(),
        (value shr 16 and 0xFF).toByte(),
        (value shr 24 and 0xFF).toByte(),
    )

    /** 4바이트가 아니면 null. 받은 바이트를 믿지 말고 길이부터 확인한다. */
    fun decodeCounter(bytes: ByteArray?): Int? {
        if (bytes == null || bytes.size != 4) return null
        return (bytes[0].toInt() and 0xFF) or
            (bytes[1].toInt() and 0xFF shl 8) or
            (bytes[2].toInt() and 0xFF shl 16) or
            (bytes[3].toInt() and 0xFF shl 24)
    }

    /**
     * UTF-8 로 바꾸되 속성 최대 길이를 넘으면 자른다. 문자가 깨지지 않게 코드 포인트 단위로 자른다.
     * (Char 단위로 세면 이모지 같은 서로게이트 쌍의 반쪽이 '?' 1바이트로 계산돼 길이가 틀린다)
     */
    fun encodeMessage(text: String): ByteArray {
        var end = 0
        var size = 0
        while (end < text.length) {
            val cp = text.codePointAt(end)
            val n = when {
                cp < 0x80 -> 1
                cp < 0x800 -> 2
                cp < 0x10000 -> 3
                else -> 4
            }
            if (size + n > MAX_ATTRIBUTE_LENGTH) break
            size += n
            end += Character.charCount(cp)
        }
        return text.substring(0, end).toByteArray(Charsets.UTF_8)
    }

    fun decodeMessage(bytes: ByteArray?): String = bytes?.toString(Charsets.UTF_8) ?: ""

    /**
     * GATT 서버의 읽기 요청 처리용. 값이 MTU-3 보다 길면 Central 스택이 offset 을 늘려 가며
     * 여러 번 읽는다(Read Blob). offset 부터 끝까지를 돌려주고, offset 이 길이를 넘으면 null
     * (→ GATT_INVALID_OFFSET 으로 응답).
     */
    fun slice(value: ByteArray, offset: Int): ByteArray? {
        if (offset < 0 || offset > value.size) return null
        return value.copyOfRange(offset, value.size)
    }
}
