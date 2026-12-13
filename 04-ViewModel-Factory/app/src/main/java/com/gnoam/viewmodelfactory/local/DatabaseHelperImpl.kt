package com.gnoam.viewmodelfactory.local

import com.gnoam.viewmodelfactory.local.Entity.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow

class DatabaseHelperImpl(private val appDatabase: AppDatabase) : DatabaseHelper {

    override fun getUsers(): Flow<List<User>> =
        flow { emit(appDatabase.userDao().getAll()) }
            .flowOn(Dispatchers.IO) // Room 은 메인 스레드 쿼리를 막는다(IllegalStateException)

    override fun insertAll(users: List<User>): Flow<Unit> = flow {
        appDatabase.userDao().insertAll(users)
        emit(Unit)
    }.flowOn(Dispatchers.IO)

}