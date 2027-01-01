package com.gnoam.mvvm.data

/**
 * 데이터의 출처와 규칙을 안다(서버 목록 + 즐겨찾기 합치기). 화면은 전혀 모른다.
 * 즐겨찾기는 메모리에만 있다. 이 객체가 살아 있는 동안만 유지된다.
 */
class UserRepository(private val api: UserApi) {

    private var users: List<User> = emptyList()
    private val favoriteIds = mutableSetOf<Int>()

    suspend fun loadUsers(fail: Boolean = false): List<User> {
        users = withFavorites(api.fetchUsers(fail))
        return users
    }

    fun toggleFavorite(id: Int): List<User> {
        if (!favoriteIds.add(id)) favoriteIds.remove(id)
        users = withFavorites(users)
        return users
    }

    private fun withFavorites(list: List<User>) = list.map { it.copy(isFavorite = it.id in favoriteIds) }
}
