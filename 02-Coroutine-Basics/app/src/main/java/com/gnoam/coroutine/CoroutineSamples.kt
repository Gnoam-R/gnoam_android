package com.gnoam.coroutine

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 화면과 분리한 순수 코루틴 로직. Activity 와 단위 테스트(runTest 가상 시간)가 같은 코드를 쓴다.
 */
object CoroutineSamples {

    /**
     * 구조화된 동시성: coroutineScope 는 안에서 launch 한 자식이 "모두" 끝나야 반환된다.
     * 출력 순서: hello → world1(1초) → world2(2초) → (반환)
     */
    suspend fun doWorld(log: (String) -> Unit) = coroutineScope {
        launch {
            delay(2_000L)
            log("world2")
        }
        launch {
            delay(1_000L)
            log("world1")
        }
        log("hello")
    }

    suspend fun fetchA(): Int {
        delay(1_000L) // 네트워크 호출 흉내
        return 10
    }

    suspend fun fetchB(): Int {
        delay(1_000L)
        return 20
    }

    /** 순차 호출: 1초 + 1초 = 약 2초 */
    suspend fun sequentialSum(): Int = fetchA() + fetchB()

    /** async 로 동시에 시작하고 await 로 모은다: 약 1초 */
    suspend fun parallelSum(): Int = coroutineScope {
        val a = async { fetchA() }
        val b = async { fetchB() }
        a.await() + b.await()
    }
}
