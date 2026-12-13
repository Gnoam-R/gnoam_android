package com.gnoam.kotlin_flow.api

import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

object RetrofitBuilder {
    // 04-ViewModel-Factory 와 같은 mock 서버. users, more-users 는 목록을, error 는 404 를 돌려준다.
    private const val BASE_URL = "https://5e510330f2c0d300147c034c.mockapi.io/"

    val apiService: ApiService = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(ApiService::class.java)
}
