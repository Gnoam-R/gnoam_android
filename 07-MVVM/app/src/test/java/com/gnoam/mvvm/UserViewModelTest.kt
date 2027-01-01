package com.gnoam.mvvm

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.gnoam.mvvm.data.User
import com.gnoam.mvvm.data.UserApi
import com.gnoam.mvvm.data.UserRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.IOException

/** 에뮬레이터 없이 화면 로직을 검증한다. 리팩터링 전에는 로직이 Activity 안에 있어 이렇게 할 수 없었다. */
@OptIn(ExperimentalCoroutinesApi::class)
class UserViewModelTest {

    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule() // LiveData 를 메인 Looper 없이 쓴다

    private val api = object : UserApi {
        var finished = 0
        override suspend fun fetchUsers(fail: Boolean): List<User> {
            delay(1_000)
            finished++
            if (fail) throw IOException("boom")
            return listOf(User(1, "a"), User(2, "b"))
        }
    }

    @Before
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher()) // viewModelScope 가 쓰는 Main 을 교체

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = UserViewModel(UserRepository(api))

    @Test
    fun `만들어지면 Loading 이었다가 Success 가 된다`() = runTest {
        val vm = viewModel()
        assertEquals(UserUiState.Loading, vm.uiState.value)

        advanceUntilIdle()
        assertEquals(UserUiState.Success(listOf(User(1, "a"), User(2, "b"))), vm.uiState.value)
    }

    @Test
    fun `실패하면 Error 가 되고 다시 불러오면 회복한다`() = runTest {
        val vm = viewModel()
        vm.load(fail = true)
        advanceUntilIdle()
        assertEquals(UserUiState.Error("불러오지 못했습니다: boom"), vm.uiState.value)

        vm.load()
        assertEquals(UserUiState.Loading, vm.uiState.value)
        advanceUntilIdle()
        assertEquals(UserUiState.Success(listOf(User(1, "a"), User(2, "b"))), vm.uiState.value)
    }

    @Test
    fun `즐겨찾기를 누르면 그 항목만 바뀐 새 Success 가 나온다`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.toggleFavorite(2)
        assertEquals(UserUiState.Success(listOf(User(1, "a"), User(2, "b", isFavorite = true))), vm.uiState.value)
    }

    @Test
    fun `불러오는 중에 온 즐겨찾기 이벤트는 무시한다`() = runTest {
        val vm = viewModel()
        vm.toggleFavorite(1)
        assertEquals(UserUiState.Loading, vm.uiState.value)

        advanceUntilIdle() // Repository 에도 반영되지 않았어야 한다
        assertEquals(UserUiState.Success(listOf(User(1, "a"), User(2, "b"))), vm.uiState.value)
    }

    @Test
    fun `연달아 불러오면 앞 요청은 취소되고 마지막 요청만 끝난다`() = runTest {
        val vm = viewModel() // 첫 요청
        advanceTimeBy(500)
        vm.load(fail = true) // 두 번째 요청
        advanceTimeBy(600)   // 첫 요청이 살아 있었다면 끝났을 시각
        assertEquals(UserUiState.Loading, vm.uiState.value)

        advanceUntilIdle()
        assertEquals(1, api.finished)
        assertEquals(UserUiState.Error("불러오지 못했습니다: boom"), vm.uiState.value)
    }
}
