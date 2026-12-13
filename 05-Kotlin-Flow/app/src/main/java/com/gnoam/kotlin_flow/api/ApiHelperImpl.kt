package com.gnoam.kotlin_flow.api

import kotlinx.coroutines.flow.flow

/**
 * suspend 함수를 cold Flow 로 감싼다. collect 될 때마다 "그때" 네트워크 요청이 나간다.
 * Retrofit 의 suspend 함수는 내부에서 스레드를 바꾸므로 flowOn(IO) 가 필요 없다.
 */
class ApiHelperImpl(private val apiService: ApiService) : ApiHelper {
    override fun getUsers() = flow { emit(apiService.getUsers()) }

    override fun getMoreUsers() = flow { emit(apiService.getMoreUsers()) }

    override fun getUsersWithError() = flow { emit(apiService.getUsersWithError()) }
}
