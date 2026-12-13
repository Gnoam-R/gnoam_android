package com.gnoam.kotlin_flow

import com.gnoam.kotlin_flow.api.ApiHelper
import com.gnoam.kotlin_flow.api.ApiUser
import com.gnoam.kotlin_flow.data.local.DatabaseHelper
import com.gnoam.kotlin_flow.data.local.entity.User
import com.gnoam.kotlin_flow.ui.FlowExamplesViewModel
import com.gnoam.kotlin_flow.ui.UiState
import com.gnoam.kotlin_flow.ui.toEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FlowExamplesViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val users = listOf(ApiUser(1, "a", "a@x.com", ""))
    private val more = listOf(ApiUser(2, "b", "b@x.com", ""))

    /** 요청마다 1초 걸리는 가짜 API. 호출 횟수도 센다. */
    private class FakeApi(val users: List<ApiUser>, val more: List<ApiUser>) : ApiHelper {
        var calls = 0
        override fun getUsers() = flow { calls++; delay(1_000); emit(users) }
        override fun getMoreUsers() = flow { calls++; delay(1_000); emit(more) }
        override fun getUsersWithError(): Flow<List<ApiUser>> = flow { throw RuntimeException("HTTP 404") }
    }

    private class FakeDb : DatabaseHelper {
        val saved = mutableListOf<User>()
        override fun getUsers() = flowOf(saved.toList())
        override fun insertAll(users: List<User>) = flow { saved += users; emit(Unit) }
        override fun clear() = flow { saved.clear(); emit(Unit) }
    }

    private fun TestScope.newViewModel(api: ApiHelper = FakeApi(users, more), db: DatabaseHelper = FakeDb()) =
        FlowExamplesViewModel(api, db)

    @Test
    fun `처음 상태는 Idle, 로딩 중에는 Loading`() = runTest(dispatcher) {
        val vm = newViewModel()
        assertEquals(UiState.Idle, vm.uiState.value)

        vm.loadSingle()
        assertEquals(UiState.Loading, vm.uiState.value) // 가짜 API 가 1초 delay 중

        advanceUntilIdle()
        assertEquals(UiState.Success(users, "network: users"), vm.uiState.value)
    }

    @Test
    fun `zip 은 두 요청을 동시에 실행해 1초, series 는 차례로 실행해 2초`() = runTest(dispatcher) {
        val vm = newViewModel()

        val t0 = currentTime
        vm.loadParallel(); advanceUntilIdle()
        assertEquals(1_000L, currentTime - t0)
        assertEquals(users + more, (vm.uiState.value as UiState.Success).users)

        val t1 = currentTime
        vm.loadSeries(); advanceUntilIdle()
        assertEquals(2_000L, currentTime - t1)
        assertEquals(users + more, (vm.uiState.value as UiState.Success).users)
    }

    @Test
    fun `room 캐시 - 처음엔 네트워크에서 받아 저장, 두 번째는 DB 에서`() = runTest(dispatcher) {
        val api = FakeApi(users, more)
        val db = FakeDb()
        val vm = newViewModel(api, db)

        vm.loadWithRoomCache(); advanceUntilIdle()
        assertEquals("network → DB 저장", (vm.uiState.value as UiState.Success).from)
        assertEquals(users.map { it.toEntity() }, db.saved)

        vm.loadWithRoomCache(); advanceUntilIdle()
        assertEquals("DB 캐시", (vm.uiState.value as UiState.Success).from)
        assertEquals(1, api.calls) // 두 번째는 네트워크를 부르지 않음
    }

    @Test
    fun `예외는 catch 에서 Error 상태가 된다`() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.loadWithError(); advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state is UiState.Error)
        assertEquals("HTTP 404", (state as UiState.Error).message)
    }

    @Test
    fun `새 요청을 하면 이전 요청은 취소된다`() = runTest(dispatcher) {
        val api = FakeApi(users, more)
        val vm = newViewModel(api)

        vm.loadSeries()      // 2초짜리
        vm.loadSingle()      // 바로 다른 요청 → series 는 취소
        advanceUntilIdle()

        assertEquals(UiState.Success(users, "network: users"), vm.uiState.value)
    }
}
