package com.gnoam.kotlin_flow.ui

import com.gnoam.kotlin_flow.api.ApiUser

/** 화면이 그릴 수 있는 상태를 전부 나열한다. when 으로 처리할 때 빠뜨리면 컴파일 에러가 난다. */
sealed interface UiState {
    data object Idle : UiState
    data object Loading : UiState
    data class Success(val users: List<ApiUser>, val from: String) : UiState
    data class Error(val message: String) : UiState
}
