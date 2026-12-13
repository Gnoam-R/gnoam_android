package com.gnoam.ble.central

/**
 * BluetoothGatt 은 한 번에 작업 하나만 처리한다. 앞 작업의 콜백이 오기 전에 다음
 * read/write/discover/MTU 를 호출하면 false 가 반환되거나 작업이 조용히 사라진다.
 *
 * 그래서 작업을 줄 세워 두고, "콜백이 오면 complete()" → 다음 작업을 시작한다.
 * Android 와 무관한 순수 Kotlin 이라 JVM 단위 테스트로 검증한다.
 */
class GattQueue(private val log: (String) -> Unit = {}) {

    private class Operation(val name: String, val start: () -> Boolean)

    private val pending = ArrayDeque<Operation>()
    private var current: Operation? = null

    /** 지금 콜백을 기다리는 작업 이름. 없으면 null */
    val running: String?
        @Synchronized get() = current?.name

    val pendingCount: Int
        @Synchronized get() = pending.size

    /** start 는 BluetoothGatt 호출을 하고, 호출이 받아들여졌으면 true 를 돌려준다. */
    @Synchronized
    fun enqueue(name: String, start: () -> Boolean) {
        pending.addLast(Operation(name, start))
        if (current == null) startNext()
    }

    /** 현재 작업의 콜백(onCharacteristicRead 등)에서 호출한다. */
    @Synchronized
    fun complete() {
        current = null
        startNext()
    }

    /** 연결이 끊기면 남은 작업은 의미가 없으므로 버린다. */
    @Synchronized
    fun clear() {
        pending.clear()
        current = null
    }

    private fun startNext() {
        while (current == null && pending.isNotEmpty()) {
            val op = pending.removeFirst()
            current = op
            if (!op.start()) {
                // 시작조차 못 한 작업은 콜백이 오지 않으므로 기다리지 않고 건너뛴다(큐가 멈추지 않게)
                log("${op.name}: 시작 실패 → 건너뜀")
                current = null
            }
        }
    }
}
