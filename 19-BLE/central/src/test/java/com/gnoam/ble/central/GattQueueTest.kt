package com.gnoam.ble.central

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GattQueueTest {

    @Test
    fun `앞 작업이 complete 되기 전에는 다음 작업을 시작하지 않는다`() {
        val started = mutableListOf<String>()
        val queue = GattQueue()

        queue.enqueue("mtu") { started += "mtu"; true }
        queue.enqueue("discover") { started += "discover"; true }
        queue.enqueue("cccd") { started += "cccd"; true }

        assertEquals(listOf("mtu"), started)
        assertEquals("mtu", queue.running)
        assertEquals(2, queue.pendingCount)

        queue.complete() // onMtuChanged
        assertEquals(listOf("mtu", "discover"), started)

        queue.complete() // onServicesDiscovered
        queue.complete() // onDescriptorWrite
        assertEquals(listOf("mtu", "discover", "cccd"), started)
        assertNull(queue.running)
    }

    @Test
    fun `시작에 실패한 작업은 건너뛰고 큐는 멈추지 않는다`() {
        val started = mutableListOf<String>()
        val logs = mutableListOf<String>()
        val queue = GattQueue { logs += it }

        queue.enqueue("read") { started += "read"; true }
        queue.enqueue("write") { started += "write"; false } // 예: writeCharacteristic 이 false 반환
        queue.enqueue("read2") { started += "read2"; true }

        queue.complete()

        assertEquals(listOf("read", "write", "read2"), started)
        assertEquals("read2", queue.running)
        assertEquals(listOf("write: 시작 실패 → 건너뜀"), logs)
    }

    @Test
    fun `clear 하면 남은 작업은 실행되지 않는다`() {
        val started = mutableListOf<String>()
        val queue = GattQueue()
        queue.enqueue("a") { started += "a"; true }
        queue.enqueue("b") { started += "b"; true }

        queue.clear() // 연결 끊김
        queue.complete() // 늦게 온 콜백

        assertEquals(listOf("a"), started)
        assertNull(queue.running)
    }
}
