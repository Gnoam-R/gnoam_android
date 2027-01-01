package com.gnoam.flow

import android.os.Bundle
import android.util.Log
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider

/**
 * [리팩터링 후] View 는 두 가지만 한다: 이벤트를 ViewModel 에 넘기고, 받은 상태를 그린다.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var progress: ProgressBar
    private lateinit var tvError: TextView
    private lateinit var listUsers: ListView
    private lateinit var adapter: ArrayAdapter<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        progress = findViewById(R.id.progress)
        tvError = findViewById(R.id.tv_error)
        listUsers = findViewById(R.id.list_users)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1)
        listUsers.adapter = adapter

        val viewModel = ViewModelProvider(this, UserViewModel.Factory)[UserViewModel::class.java]
        Log.d(TAG, "onCreate Activity@${hashCode()} ViewModel@${viewModel.hashCode()}")

        // 이벤트: View → ViewModel
        findViewById<Button>(R.id.bt_refresh).setOnClickListener { viewModel.load() }
        findViewById<Button>(R.id.bt_refresh_fail).setOnClickListener { viewModel.load(fail = true) }
        listUsers.setOnItemClickListener { _, _, position, _ ->
            val state = viewModel.uiState.value
            if (state is UserUiState.Success) viewModel.toggleFavorite(state.users[position].id)
        }

        // 상태: ViewModel → View. 재생성된 Activity 도 STARTED 가 되면 마지막 상태를 받는다(observe 하는 줄에서 바로 그려지는 것은 아니다).
        viewModel.uiState.observe(this, ::render)
    }

    private fun render(state: UserUiState) {
        progress.isVisible = state is UserUiState.Loading
        tvError.isVisible = state is UserUiState.Error
        listUsers.isVisible = state is UserUiState.Success
        when (state) {
            UserUiState.Loading -> Unit
            is UserUiState.Error -> tvError.text = state.message
            is UserUiState.Success -> {
                adapter.clear()
                adapter.addAll(state.users.map { if (it.isFavorite) "★ ${it.name}" else "☆ ${it.name}" })
            }
        }
    }

    companion object {
        private const val TAG = "FlowDemo"
    }
}
