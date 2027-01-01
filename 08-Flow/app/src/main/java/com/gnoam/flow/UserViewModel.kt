package com.gnoam.flow

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.gnoam.flow.data.FakeUserApi
import com.gnoam.flow.data.UserRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * 화면 상태를 들고 있고, 화면의 이벤트를 받아 상태를 바꾼다.
 * View 나 Activity(Activity Context 포함)를 참조하지 않는다. 참조하면 재생성 뒤 옛 Activity 가 누수된다.
 */
class UserViewModel(private val repository: UserRepository) : ViewModel() {

    private val _uiState = MutableStateFlow<UserUiState>(UserUiState.Loading) // 초기값이 꼭 필요하다
    val uiState: StateFlow<UserUiState> = _uiState.asStateFlow() // 밖에서는 읽기만 한다

    private var loadJob: Job? = null

    init {
        load()
    }

    fun load(fail: Boolean = false) {
        loadJob?.cancel() // 연달아 누르면 마지막 요청만 남긴다
        _uiState.value = UserUiState.Loading
        loadJob = viewModelScope.launch {
            _uiState.value = try {
                UserUiState.Success(repository.loadUsers(fail))
            } catch (e: IOException) { // Exception 으로 잡으면 취소(CancellationException)까지 에러로 표시된다
                UserUiState.Error("불러오지 못했습니다: ${e.message}")
            }
        }
    }

    fun toggleFavorite(id: Int) {
        if (_uiState.value !is UserUiState.Success) return
        _uiState.value = UserUiState.Success(repository.toggleFavorite(id))
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { UserViewModel(UserRepository(FakeUserApi())) }
        }
    }
}
