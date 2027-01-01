package com.gnoam.flowtest

import com.gnoam.flowtest.data.User
import com.gnoam.flowtest.data.UserApi
import com.gnoam.flowtest.data.UserRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class UserRepositoryTest {

    private val api = object : UserApi {
        var calls = 0
        var failures = 0 // 처음 몇 번을 실패시킬지
        override suspend fun fetchUsers(query: String, fail: Boolean): List<User> {
            calls++
            if (calls <= failures) throw IOException("boom $calls")
            return listOf(User(1, "a"), User(2, "b"))
        }
    }
    private val repository = UserRepository(api)

    @Test
    fun `cold - 수집할 때마다 요청하고, 수집하지 않으면 요청하지 않는다`() = runTest {
        val users = repository.users("")
        assertEquals(0, api.calls)
        users.first()
        users.first()
        assertEquals(2, api.calls)
    }

    @Test
    fun `즐겨찾기를 바꾸면 재요청 없이 새 목록이 나온다`() = runTest {
        val seen = mutableListOf<List<User>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { repository.users("").toList(seen) }

        repository.toggleFavorite(2)
        repository.toggleFavorite(2)

        assertEquals(listOf(false, true, false), seen.map { it[1].isFavorite })
        assertEquals(1, api.calls)
    }

    @Test
    fun `두 번 실패해도 세 번째에 성공하면 호출한 쪽은 실패를 모른다 - retry`() = runTest {
        api.failures = 2
        assertEquals(2, repository.users("").first().size)
        assertEquals(3, api.calls)
    }

    @Test
    fun `세 번 모두 실패하면 예외가 전달된다`() = runTest {
        api.failures = 3
        val error = runCatching { repository.users("").first() }.exceptionOrNull()
        assertEquals("boom 3", (error as IOException).message)
        assertEquals(3, api.calls)
    }
}
