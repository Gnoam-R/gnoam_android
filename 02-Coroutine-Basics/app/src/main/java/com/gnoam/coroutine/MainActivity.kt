package com.gnoam.coroutine

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {
    private val TAG = "MainActivity1004"

    private lateinit var tvLog: TextView
    private var tickerJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tvLog = findViewById(R.id.tv_log)

        findViewById<Button>(R.id.bt_run_blocking).setOnClickListener { runBlockingDemo() }
        findViewById<Button>(R.id.bt_launch).setOnClickListener { launchDemo() }
        findViewById<Button>(R.id.bt_async).setOnClickListener { asyncDemo() }
        findViewById<Button>(R.id.bt_with_context).setOnClickListener { withContextDemo() }
        findViewById<Button>(R.id.bt_start_ticker).setOnClickListener { startTicker() }
        findViewById<Button>(R.id.bt_cancel_ticker).setOnClickListener { cancelTicker() }
    }

    /**
     * runBlocking 은 안의 코루틴이 끝날 때까지 "현재 스레드"를 블록한다.
     * 메인 스레드에서 부르면 그동안 화면이 멈춘다(5초 이상이면 ANR). main()·테스트용이지 앱 코드용이 아니다.
     * 로그를 블록 안에서 TextView 에 써도 메인이 막혀 있어 화면엔 끝난 뒤 한꺼번에 보인다.
     */
    private fun runBlockingDemo() {
        val start = SystemClock.elapsedRealtime()
        runBlocking {
            CoroutineSamples.doWorld { log(it) }
        }
        log("runBlocking finish — 메인 스레드가 ${SystemClock.elapsedRealtime() - start}ms 동안 멈춰 있었음")
    }

    /** lifecycleScope 는 메인 디스패처에서 돌지만 delay 동안 스레드를 놓아주므로 화면이 멈추지 않는다. */
    private fun launchDemo() {
        lifecycleScope.launch {
            CoroutineSamples.doWorld { log(it) }
            log("launch finish (onDestroy 되면 자동 취소)")
        }
        log("launch 직후 — 버튼 클릭 처리는 바로 끝남")
    }

    private fun asyncDemo() {
        lifecycleScope.launch {
            var start = SystemClock.elapsedRealtime()
            val seq = CoroutineSamples.sequentialSum()
            log("순차 합=$seq, ${SystemClock.elapsedRealtime() - start}ms")

            start = SystemClock.elapsedRealtime()
            val par = CoroutineSamples.parallelSum()
            log("병렬 합=$par, ${SystemClock.elapsedRealtime() - start}ms")
        }
    }

    /** 블로킹 작업은 IO 스레드 풀로 보내고, 결과를 받은 뒤엔 다시 메인에서 이어진다. */
    private fun withContextDemo() {
        lifecycleScope.launch {
            log("before: ${Thread.currentThread().name}")
            val result = withContext(Dispatchers.IO) {
                Thread.sleep(500) // 블로킹 I/O 흉내
                "IO 작업 결과 (${Thread.currentThread().name})"
            }
            log(result)
            log("after: ${Thread.currentThread().name}")
        }
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = lifecycleScope.launch {
            try {
                var count = 0
                while (true) {
                    log("tick ${++count}")
                    delay(500) // delay 는 취소 지점: cancel() 되면 여기서 CancellationException
                }
            } catch (e: CancellationException) {
                log("취소됨: ${e.javaClass.simpleName}")
                throw e // CancellationException 은 삼키지 말고 다시 던진다
            } finally {
                log("finally: 자원 정리")
            }
        }
    }

    private fun cancelTicker() {
        tickerJob?.cancel()
    }

    private fun log(text: String) {
        Log.e(TAG, text)
        tvLog.text = "${tvLog.text}\n$text".trim()
    }
}
