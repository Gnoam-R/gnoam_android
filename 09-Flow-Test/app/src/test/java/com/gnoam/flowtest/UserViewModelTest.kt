package com.gnoam.flowtest

import com.gnoam.flowtest.data.User
import com.gnoam.flowtest.data.UserApi
import com.gnoam.flowtest.data.UserRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** StateFlow 는 순수 Kotlin 이라 LiveData 때 필요하던 InstantTaskExecutorRule 이 없다. */
@OptIn(ExperimentalCoroutinesApi::class)
class UserViewModelTest {

    private val api = object : UserApi {
        val started = mutableListOf<String>()
        val finished = mutableListOf<String>()
        override suspend fun fetchUsers(query: String, fail: Boolean): List<User> {
            started += query
            delay(1_000)
            finished += query
            if (fail) throw IOException("boom")
            return listOf(User(1, "a"), User(2, "b")).filter { query in it.name }
        }
    }
    private val vm by lazy { UserViewModel(UserRepository(api)) }

    private val a = User(1, "a")
    private val b = User(2, "b")

    @Before
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher()) // viewModelScope 가 쓰는 Main 을 교체

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** 화면 역할. WhileSubscribed 라서 수집자가 없으면 아무 일도 일어나지 않는다. */
    private fun TestScope.openScreen(): Job =
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

    private fun TestScope.passTime(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    @Test
    fun `수집자가 없으면 요청하지 않고, 수집하면 Loading 뒤 Success 가 된다`() = runTest {
        vm
        passTime(2_000)
        assertEquals(emptyList<String>(), api.started)

        openScreen()
        runCurrent()
        assertEquals(UserUiState.Loading, vm.uiState.value)
        passTime(1_000)
        assertEquals(UserUiState.Success(listOf(a, b)), vm.uiState.value)
    }

    @Test
    fun `빠르게 입력하면 마지막 검색어로 한 번만 요청한다 - debounce`() = runTest {
        openScreen()
        passTime(1_000)

        vm.setQuery("x"); passTime(100)
        vm.setQuery("xb"); passTime(100)
        vm.setQuery("b"); passTime(299)
        assertEquals(listOf(""), api.started)

        passTime(1)
        assertEquals(listOf("", "b"), api.started)
        passTime(1_000)
        assertEquals(UserUiState.Success(listOf(b)), vm.uiState.value)
    }

    @Test
    fun `요청 중에 검색어가 바뀌면 앞 요청은 취소된다 - flatMapLatest`() = runTest {
        openScreen()
        passTime(1_000)

        vm.setQuery("a"); passTime(300 + 500) // "a" 요청이 절반쯤 진행됨
        vm.setQuery("b"); passTime(300 + 1_000)

        assertEquals(listOf("", "a", "b"), api.started)
        assertEquals(listOf("", "b"), api.finished)
        assertEquals(UserUiState.Success(listOf(b)), vm.uiState.value)
    }

    @Test
    fun `실패한 뒤에도 흐름이 살아 있어 새로고침하면 회복한다`() = runTest {
        openScreen()
        vm.refresh(fail = true); passTime(3 * 1_000 + 2 * 500) // 재시도 2번까지 모두 실패
        assertEquals(UserUiState.Error("불러오지 못했습니다: boom"), vm.uiState.value)

        vm.refresh(); runCurrent()
        assertEquals(UserUiState.Loading, vm.uiState.value)
        passTime(1_000)
        assertEquals(UserUiState.Success(listOf(a, b)), vm.uiState.value)
    }

    @Test
    fun `실패는 그 요청에만 적용되고, 이어서 검색하면 성공한다`() = runTest {
        openScreen()
        vm.refresh(fail = true); passTime(3 * 1_000 + 2 * 500)
        vm.setQuery("b"); passTime(300 + 1_000)
        assertEquals(UserUiState.Success(listOf(b)), vm.uiState.value)
    }

    @Test
    fun `같은 새로고침을 두 번 눌러도 매번 요청한다`() = runTest {
        openScreen()
        passTime(1_000)
        vm.refresh(); passTime(1_000)
        vm.refresh(); passTime(1_000)
        assertEquals(3, api.finished.size)
    }

    @Test
    fun `즐겨찾기를 누르면 재요청 없이 상태만 바뀐다`() = runTest {
        openScreen()
        passTime(1_000)
        vm.toggleFavorite(b); runCurrent()
        assertEquals(UserUiState.Success(listOf(a, b.copy(isFavorite = true))), vm.uiState.value)
        assertEquals(1, api.started.size)
    }

    @Test
    fun `메시지는 수집 중인 화면에만 한 번 전달되고, 다시 열린 화면에는 오지 않는다 - SharedFlow`() = runTest {
        val first = mutableListOf<String>()
        val second = mutableListOf<String>()
        val firstScreen = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.messages.toList(first) }
        vm.toggleFavorite(a); runCurrent()
        firstScreen.cancel()

        vm.toggleFavorite(b); runCurrent() // 수집자가 없어 사라진다
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.messages.toList(second) }
        runCurrent()

        assertEquals(listOf("a 즐겨찾기 추가"), first)
        assertEquals(emptyList<String>(), second)
    }

    @Test
    fun `화면이 5초 안에 돌아오면 재요청하지 않고, 넘으면 다시 요청한다 - WhileSubscribed`() = runTest {
        val first = openScreen()
        passTime(1_000)

        first.cancel(); passTime(4_999)
        val second = openScreen(); passTime(1_000)
        assertEquals(1, api.started.size)

        second.cancel(); passTime(5_001)
        openScreen(); passTime(1_000)
        assertEquals(2, api.started.size)
    }
}
