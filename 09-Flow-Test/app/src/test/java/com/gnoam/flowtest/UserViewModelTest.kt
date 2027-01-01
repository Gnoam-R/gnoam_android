package com.gnoam.flowtest

import app.cash.turbine.test
import app.cash.turbine.turbineScope
import com.gnoam.flowtest.FakeApi.Companion.A
import com.gnoam.flowtest.FakeApi.Companion.B
import com.gnoam.flowtest.UserUiState.Error
import com.gnoam.flowtest.UserUiState.Loading
import com.gnoam.flowtest.UserUiState.Success
import com.gnoam.flowtest.data.UserRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * test { } 블록이 화면 역할을 한다. 블록이 열려 있는 동안만 수집하므로 WhileSubscribed 도 그대로 시험할 수 있다.
 * 블록이 끝날 때까지 도착한 값 중 확인하지 않은 것이 있으면 실패한다. 그 뒤에 올 값은 보지 못하므로,
 * "더는 없다"가 중요하면 delay 로 시간을 보낸 뒤 expectNoEvents 로 확인한다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UserViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val api = FakeApi()
    private val vm by lazy { UserViewModel(UserRepository(api)) }

    @Test
    fun `수집자가 없으면 요청하지 않고, 수집하면 Loading 뒤 Success 가 된다`() = runTest {
        vm
        delay(2_000)
        assertEquals(emptyList<String>(), api.started)

        vm.uiState.test {
            assertEquals(Loading, awaitItem())
            assertEquals(Success(listOf(A, B)), awaitItem())
        }
    }

    @Test
    fun `빠르게 입력하면 마지막 검색어로 한 번만 요청한다 - debounce`() = runTest {
        vm.uiState.test {
            skipItems(2) // 첫 Loading, Success
            vm.setQuery("x"); delay(100)
            vm.setQuery("xb"); delay(100)
            vm.setQuery("b")
            val typedAt = currentTime

            assertEquals(Loading, awaitItem())
            assertEquals(300, currentTime - typedAt) // 입력이 멈추고 300ms 뒤에야 시작
            assertEquals(Success(listOf(B)), awaitItem())
            delay(2_000)
            expectNoEvents()
        }
        assertEquals(listOf("", "b"), api.started)
    }

    @Test
    fun `검색어를 비우면 기다리지 않고 바로 요청한다`() = runTest {
        vm.uiState.test {
            skipItems(2)
            vm.setQuery("b"); skipItems(2)
            val clearedAt = currentTime
            vm.setQuery("")
            assertEquals(Loading, awaitItem())
            assertEquals(0, currentTime - clearedAt)
            assertEquals(Success(listOf(A, B)), awaitItem())
        }
    }

    @Test
    fun `입력했다가 300ms 안에 원래 검색어로 돌아오면 아무 일도 없다 - distinctUntilChanged`() = runTest {
        vm.uiState.test {
            skipItems(2)
            vm.setQuery("b"); skipItems(2)
            vm.setQuery("bx"); delay(100)
            vm.setQuery("b"); delay(2_000)
            expectNoEvents()
        }
        assertEquals(listOf("", "b"), api.started)
    }

    @Test
    fun `요청 중에 검색어가 바뀌면 앞 요청은 취소되고 그 결과는 보이지 않는다 - flatMapLatest`() = runTest {
        vm.uiState.test {
            skipItems(2)
            vm.setQuery("a")
            assertEquals(Loading, awaitItem())
            delay(500) // "a" 요청이 절반쯤 진행됨
            vm.setQuery("b")
            assertEquals(Success(listOf(B)), awaitItem()) // Success(a) 가 먼저 오면 실패한다
        }
        assertEquals(listOf("", "a", "b"), api.started)
        assertEquals(listOf("", "b"), api.finished)
    }

    @Test
    fun `재시도하는 동안은 Loading 이고, 모두 실패해야 Error 가 된다`() = runTest {
        vm.uiState.test {
            skipItems(2)
            vm.refresh(fail = true)
            assertEquals(Loading, awaitItem())
            val startedAt = currentTime
            assertEquals(Error("불러오지 못했습니다: boom"), awaitItem())
            assertEquals(3 * 1_000L + 2 * 500L, currentTime - startedAt)
        }
    }

    @Test
    fun `실패한 뒤에도 흐름이 살아 있어 새로고침하거나 검색하면 회복한다`() = runTest {
        vm.uiState.test {
            skipItems(2)
            vm.refresh(fail = true); skipItems(1)
            assertEquals(Error("불러오지 못했습니다: boom"), awaitItem())
            vm.refresh()
            assertEquals(Loading, awaitItem())
            assertEquals(Success(listOf(A, B)), awaitItem())

            vm.refresh(fail = true); skipItems(1)
            assertEquals(Error("불러오지 못했습니다: boom"), awaitItem())
            vm.setQuery("b")
            assertEquals(Loading, awaitItem())
            assertEquals(Success(listOf(B)), awaitItem())
        }
    }

    @Test
    fun `같은 새로고침을 두 번 눌러도 매번 요청한다`() = runTest {
        vm.uiState.test {
            skipItems(2)
            repeat(2) {
                vm.refresh()
                assertEquals(Loading, awaitItem())
                assertEquals(Success(listOf(A, B)), awaitItem())
            }
        }
        assertEquals(3, api.finished.size)
    }

    @Test
    fun `즐겨찾기를 누르면 Loading 없이 목록만 바뀌고 메시지가 한 번 온다`() = runTest {
        turbineScope { // Flow 두 개를 함께 본다
            val states = vm.uiState.testIn(backgroundScope)
            val messages = vm.messages.testIn(backgroundScope)
            states.skipItems(2)

            vm.toggleFavorite(B)

            assertEquals(Success(listOf(A, B.copy(isFavorite = true))), states.awaitItem())
            assertEquals("b 즐겨찾기 추가", messages.awaitItem())
            delay(2_000)
            states.expectNoEvents()
            messages.expectNoEvents()
        }
        assertEquals(1, api.started.size)
    }

    @Test
    fun `수집자가 없을 때 보낸 메시지는 나중에 열린 화면에 오지 않는다 - SharedFlow`() = runTest {
        vm.toggleFavorite(A)
        runCurrent() // 수집자가 없는 상태에서 emit 까지 끝낸다
        vm.messages.test {
            runCurrent()
            expectNoEvents()
        }
    }

    @Test
    fun `화면이 5초 안에 돌아오면 재요청하지 않고, 넘으면 다시 요청한다 - WhileSubscribed`() = runTest {
        vm.uiState.test { skipItems(2) }

        delay(4_999)
        vm.uiState.test {
            assertEquals(Success(listOf(A, B)), awaitItem()) // 마지막 상태를 바로 받는다
            delay(2_000)
            expectNoEvents()
        }
        assertEquals(1, api.started.size)

        delay(5_001)
        vm.uiState.test {
            assertEquals(Success(listOf(A, B)), awaitItem()) // 옛 목록이 먼저 보이고
            assertEquals(Loading, awaitItem()) // 다시 불러온다
            assertEquals(Success(listOf(A, B)), awaitItem())
        }
        assertEquals(2, api.started.size)
    }
}
