package com.gnoam.mvvm

import com.gnoam.mvvm.data.User
import com.gnoam.mvvm.data.UserApi
import com.gnoam.mvvm.data.UserRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class UserRepositoryTest {

    private val api = object : UserApi {
        override suspend fun fetchUsers(fail: Boolean) = listOf(User(1, "a"), User(2, "b"))
    }

    @Test
    fun `즐겨찾기는 누를 때마다 켜지고 꺼진다`() = runTest {
        val repository = UserRepository(api)
        repository.loadUsers()

        assertEquals(listOf(false, true), repository.toggleFavorite(2).map { it.isFavorite })
        assertEquals(listOf(false, false), repository.toggleFavorite(2).map { it.isFavorite })
    }

    @Test
    fun `다시 불러와도 즐겨찾기가 합쳐져 나온다`() = runTest {
        val repository = UserRepository(api)
        repository.loadUsers()
        repository.toggleFavorite(1)

        assertEquals(listOf(true, false), repository.loadUsers().map { it.isFavorite })
    }
}
