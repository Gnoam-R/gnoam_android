package com.gnoam.flow

import com.gnoam.flow.data.User
import com.gnoam.flow.data.UserApi
import com.gnoam.flow.data.UserRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UserRepositoryTest {

    private val api = object : UserApi {
        var calls = 0
        override suspend fun fetchUsers(query: String, fail: Boolean): List<User> {
            calls++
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
}
