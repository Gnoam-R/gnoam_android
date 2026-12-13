package com.gnoam.kotlin_flow.data.local

import com.gnoam.kotlin_flow.data.local.entity.User
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class DatabaseHelperImpl(private val appDatabase: AppDatabase) : DatabaseHelper {

    override fun getUsers(): Flow<List<User>> = flow { emit(appDatabase.userDao().getAll()) }

    override fun insertAll(users: List<User>): Flow<Unit> = flow {
        appDatabase.userDao().insertAll(users)
        emit(Unit)
    }

    override fun clear(): Flow<Unit> = flow {
        appDatabase.userDao().deleteAll()
        emit(Unit)
    }
}
