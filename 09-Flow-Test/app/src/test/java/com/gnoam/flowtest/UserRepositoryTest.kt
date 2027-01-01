package com.gnoam.flowtest

import app.cash.turbine.test
import com.gnoam.flowtest.FakeApi.Companion.A
import com.gnoam.flowtest.FakeApi.Companion.B
import com.gnoam.flowtest.data.UserRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class UserRepositoryTest {

    private val api = FakeApi()
    private val repository = UserRepository(api)

    @Test
    fun `cold - 수집할 때마다 요청하고, 수집하지 않으면 요청하지 않는다`() = runTest {
        val users = repository.users("")
        assertEquals(0, api.started.size)
        repeat(2) {
            users.test { assertEquals(listOf(A, B), awaitItem()) } // 끝나지 않는 Flow 지만 블록이 끝나면 수집이 취소된다
        }
        assertEquals(2, api.started.size)
    }

    @Test
    fun `즐겨찾기를 바꾸면 재요청 없이 새 목록이 나온다`() = runTest {
        repository.users("").test {
            assertEquals(listOf(A, B), awaitItem())
            repository.toggleFavorite(2)
            assertEquals(listOf(A, B.copy(isFavorite = true)), awaitItem())
            repository.toggleFavorite(2)
            assertEquals(listOf(A, B), awaitItem())
        }
        assertEquals(1, api.started.size)
    }

    @Test
    fun `두 번 실패해도 세 번째에 성공하면 수집하는 쪽은 실패를 모른다 - retry`() = runTest {
        api.failures = 2
        repository.users("").test {
            assertEquals(listOf(A, B), awaitItem()) // 에러가 먼저 오면 awaitItem 이 실패한다
            assertEquals(3 * 1_000L + 2 * 500L, currentTime)
            delay(2_000)
            expectNoEvents()
        }
        assertEquals(3, api.started.size)
    }

    @Test
    fun `세 번 모두 실패하면 예외가 전달된다`() = runTest {
        api.failures = 3
        repository.users("").test {
            assertTrue(awaitError() is IOException)
        }
        assertEquals(3, api.started.size)
    }
}
