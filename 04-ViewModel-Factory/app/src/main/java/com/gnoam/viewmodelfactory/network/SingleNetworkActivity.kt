package com.gnoam.viewmodelfactory.network

import android.os.Bundle
import android.view.View
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.gnoam.viewmodelfactory.R
import com.gnoam.viewmodelfactory.api.ApiHelperImpl
import com.gnoam.viewmodelfactory.api.RetrofitBuilder
import com.gnoam.viewmodelfactory.base.ApiUserAdapter
import com.gnoam.viewmodelfactory.local.DatabaseBuilder
import com.gnoam.viewmodelfactory.local.DatabaseHelperImpl
import com.gnoam.viewmodelfactory.util.Status
import com.gnoam.viewmodelfactory.util.ViewModelFactory

class SingleNetworkActivity : AppCompatActivity() {
    private lateinit var viewModel: SingleNetworkViewModel
    private lateinit var recyclerView: RecyclerView
    private lateinit var progressBar: ProgressBar
    private lateinit var adapter: ApiUserAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_single_network)
        setupUI()
        setupViewModel()
        setupObserver()
    }

    private fun setupUI() {
        recyclerView = findViewById(R.id.recyclerView)
        progressBar = findViewById(R.id.progressBar)
        adapter = ApiUserAdapter(arrayListOf())
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter
        recyclerView.addItemDecoration(
            DividerItemDecoration(
                recyclerView.context,
                (recyclerView.layoutManager as LinearLayoutManager).orientation
            )
        )
    }

    private fun setupObserver() {
        viewModel.getUsers().observe(this) {
            when (it.status) {
                Status.SUCCESS -> {
                    progressBar.visibility = View.GONE
                    it.data?.let { users -> adapter.addData(users) }
                    recyclerView.visibility = View.VISIBLE
                }
                Status.LOADING -> {
                    progressBar.visibility = View.VISIBLE
                    recyclerView.visibility = View.GONE
                }
                Status.ERROR -> {
                    progressBar.visibility = View.GONE
                    Toast.makeText(this, it.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /**
     * ViewModel 생성자에 인자(apiHelper, dbHelper)가 있으므로 기본 Factory 로는 만들 수 없다.
     * → 우리가 만든 ViewModelFactory 를 넘겨 ViewModelProvider 가 "처음 한 번만" 생성하게 한다.
     *   화면 회전으로 Activity 가 다시 만들어져도 같은 ViewModel 인스턴스를 돌려준다(네트워크 재호출 없음).
     */
    private fun setupViewModel() {
        viewModel = ViewModelProvider(
            this,
            ViewModelFactory(
                ApiHelperImpl(RetrofitBuilder.apiService),
                DatabaseHelperImpl(DatabaseBuilder.getInstance(applicationContext))
            )
        )[SingleNetworkViewModel::class.java]
    }
}
