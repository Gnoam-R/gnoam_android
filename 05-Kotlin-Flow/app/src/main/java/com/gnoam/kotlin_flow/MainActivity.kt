package com.gnoam.kotlin_flow

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import com.gnoam.kotlin_flow.databinding.ActivityMainBinding
import com.gnoam.kotlin_flow.ui.ApiUserAdapter
import com.gnoam.kotlin_flow.ui.FlowExamplesViewModel
import com.gnoam.kotlin_flow.ui.UiState
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    lateinit var binding: ActivityMainBinding

    private val adapter = ApiUserAdapter()
    private lateinit var viewModel: FlowExamplesViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        viewModel = ViewModelProvider(this, FlowExamplesViewModel.Factory)[FlowExamplesViewModel::class.java]

        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.addItemDecoration(DividerItemDecoration(this, DividerItemDecoration.VERTICAL))

        binding.btSingle.setOnClickListener { viewModel.loadSingle() }
        binding.btParallel.setOnClickListener { viewModel.loadParallel() }
        binding.btSeries.setOnClickListener { viewModel.loadSeries() }
        binding.btRoom.setOnClickListener { viewModel.loadWithRoomCache() }
        binding.btClear.setOnClickListener { viewModel.clearCache() }
        binding.btError.setOnClickListener { viewModel.loadWithError() }

        /*
         * repeatOnLifecycle(STARTED): 화면이 보일 때만 collect 하고, onStop 에서 collect 를 취소했다가
         * 다시 onStart 에서 재시작한다. lifecycleScope.launch { collect } 만 쓰면 백그라운드에서도 계속 수집한다.
         * StateFlow 라서 재시작하면 최신 상태 하나를 바로 다시 받는다.
         */
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::render)
            }
        }
    }

    private fun render(state: UiState) {
        binding.progressBar.visibility = if (state is UiState.Loading) View.VISIBLE else View.GONE
        when (state) {
            UiState.Idle -> {
                binding.tvState.text = "Idle — 버튼을 눌러 보세요"
                adapter.submitList(emptyList())
            }
            UiState.Loading -> binding.tvState.text = "Loading…"
            is UiState.Success -> {
                binding.tvState.text = "Success: ${state.users.size}명 (${state.from})"
                adapter.submitList(state.users)
            }
            is UiState.Error -> {
                binding.tvState.text = "Error: ${state.message}"
                adapter.submitList(emptyList())
            }
        }
    }
}
