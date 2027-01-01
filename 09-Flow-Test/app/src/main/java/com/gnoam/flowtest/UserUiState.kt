package com.gnoam.flowtest

import com.gnoam.flowtest.data.User

/** 화면이 가질 수 있는 상태 전부. 한 번에 하나만 될 수 있어서 "로딩이면서 에러" 같은 조합이 생기지 않는다. */
sealed interface UserUiState {
    data object Loading : UserUiState
    data class Success(val users: List<User>) : UserUiState
    data class Error(val message: String) : UserUiState
}
