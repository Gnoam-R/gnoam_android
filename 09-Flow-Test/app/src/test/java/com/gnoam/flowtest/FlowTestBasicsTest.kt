package com.gnoam.flowtest

import app.cash.turbine.test
import app.cash.turbine.turbineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 도구의 동작을 확인하는 테스트. 앱 코드와 상관없다. README Step 2, 5-1 에서 쓴다. */
@OptIn(ExperimentalCoroutinesApi::class)
class FlowTestBasicsTest {

    @Test
    fun `runTest 안의 delay 는 실제로 기다리지 않고 가상 시계만 움직인다`() = runTest {
        val realStart = System.nanoTime()
        delay(60_000)
        assertEquals(60_000, currentTime)
        assertTrue((System.nanoTime() - realStart) / 1_000_000 < 10_000)
    }

    @Test
    fun `launch 는 Standard 에서는 나중에, Unconfined 에서는 바로 실행된다`() = runTest {
        val log = mutableListOf<String>()
        launch { log += "standard" }
        launch(UnconfinedTestDispatcher(testScheduler)) { log += "unconfined" }
        assertEquals(listOf("unconfined"), log)
        runCurrent()
        assertEquals(listOf("unconfined", "standard"), log)
    }

    @Test
    fun `확인하지 않은 값이 남으면 test 블록이 실패한다`() = runTest {
        val error = runCatching {
            flowOf(1, 2).test { assertEquals(1, awaitItem()) }
        }.exceptionOrNull()
        assertTrue(error is AssertionError)
        assertTrue(error!!.message!!.contains("Unconsumed events found"))
    }

    @Test
    fun `StateFlow 는 느린 수집자에게 중간 값을 건너뛴다`() = runTest {
        val state = MutableStateFlow(0)
        val seen = mutableListOf<Int>()
        backgroundScope.launch { state.collect { seen += it } } // Standard: 나중에 실행
        runCurrent()
        state.value = 1
        state.value = 2
        runCurrent()
        assertEquals(listOf(0, 2), seen)
    }

    @Test
    fun `Turbine 은 Unconfined 로 수집해 테스트가 넣은 중간 값도 받는다`() = runTest {
        // 위쪽 Flow 에서 이미 합쳐져 사라진 값까지 되살리지는 못한다
        val state = MutableStateFlow(0)
        state.test {
            state.value = 1
            state.value = 2
            assertEquals(listOf(0, 1, 2), List(3) { awaitItem() })
        }
    }

    @Test
    fun `SharedFlow(replay = 0) 는 수집을 시작한 뒤에 보낸 값만 온다`() = runTest {
        val events = MutableSharedFlow<String>()
        events.emit("먼저")
        turbineScope {
            val turbine = events.testIn(backgroundScope)
            events.emit("나중")
            assertEquals("나중", turbine.awaitItem())
        }
    }

    @Test
    fun `끝나는 Flow 는 완료까지, 실패하는 Flow 는 에러까지 확인한다`() = runTest {
        flowOf(1).test {
            assertEquals(1, awaitItem())
            awaitComplete()
        }
        flow<Int> { error("boom") }.test {
            assertEquals("boom", awaitError().message)
        }
    }
}
