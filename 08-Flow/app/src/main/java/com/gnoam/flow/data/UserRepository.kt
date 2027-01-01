package com.gnoam.flow.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update

class UserRepository(private val api: UserApi) {

    /** hot: 수집자가 없어도 현재 값을 가지고 있다. */
    private val favoriteIds = MutableStateFlow<Set<Int>>(emptySet())

    /**
     * cold: 수집할 때마다 서버에 요청한다.
     * 즐겨찾기가 바뀌면 combine 이 마지막 목록과 다시 합쳐 내보낸다(서버 재요청 없음).
     */
    fun users(query: String, fail: Boolean = false): Flow<List<User>> =
        flow { emit(api.fetchUsers(query, fail)) }
            .combine(favoriteIds) { users, ids -> users.map { it.copy(isFavorite = it.id in ids) } }

    fun toggleFavorite(id: Int) {
        favoriteIds.update { if (id in it) it - id else it + id }
    }
}
