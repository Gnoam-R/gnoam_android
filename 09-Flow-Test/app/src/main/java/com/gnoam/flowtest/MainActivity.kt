package com.gnoam.flowtest

import android.os.Bundle
import android.util.Log
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

/**
 * View 는 두 가지만 한다: 이벤트를 ViewModel 에 넘기고, 받은 상태를 그린다.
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
        findViewById<Button>(R.id.bt_refresh).setOnClickListener { viewModel.refresh() }
        findViewById<Button>(R.id.bt_refresh_fail).setOnClickListener { viewModel.refresh(fail = true) }
        findViewById<EditText>(R.id.et_query).doAfterTextChanged { viewModel.setQuery(it.toString()) }
        listUsers.setOnItemClickListener { _, _, position, _ ->
            val state = viewModel.uiState.value
            if (state is UserUiState.Success) viewModel.toggleFavorite(state.users[position])
        }

        // 상태: ViewModel → View. StateFlow 는 생명주기를 모르므로 STARTED 동안만 수집하게 직접 감싼다.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // collect 는 끝나지 않는다. 이어서 쓰면 두 번째 collect 에 닿지 못하므로 각각 launch 한다
                launch { viewModel.uiState.collect(::render) }
                launch { viewModel.messages.collect(::showMessage) }
            }
        }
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

    private fun showMessage(text: String) {
        Log.d(TAG, "메시지 표시: $text")
        Snackbar.make(listUsers, text, Snackbar.LENGTH_SHORT).show()
    }

    companion object {
        private const val TAG = "FlowTestDemo"
    }
}
