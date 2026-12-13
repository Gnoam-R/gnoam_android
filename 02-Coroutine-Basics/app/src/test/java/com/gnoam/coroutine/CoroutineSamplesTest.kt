package com.gnoam.coroutine

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** runTest 는 delay 를 가상 시간으로 건너뛰어 2초짜리 코드도 즉시 끝난다. currentTime 으로 경과 시간을 확인한다. */
@OptIn(ExperimentalCoroutinesApi::class)
class CoroutineSamplesTest {

    @Test
    fun `coroutineScope 는 자식이 모두 끝난 뒤 반환된다`() = runTest {
        val logs = mutableListOf<String>()
        CoroutineSamples.doWorld { logs += it }
        logs += "finish"

        assertEquals(listOf("hello", "world1", "world2", "finish"), logs)
        assertEquals(2_000L, currentTime)
    }

    @Test
    fun `순차 호출은 1초 + 1초`() = runTest {
        assertEquals(30, CoroutineSamples.sequentialSum())
        assertEquals(2_000L, currentTime)
    }

    @Test
    fun `async 병렬 호출은 1초`() = runTest {
        assertEquals(30, CoroutineSamples.parallelSum())
        assertEquals(1_000L, currentTime)
    }
}
