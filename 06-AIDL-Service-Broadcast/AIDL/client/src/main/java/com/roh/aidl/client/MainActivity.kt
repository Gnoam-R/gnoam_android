package com.roh.aidl.client

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.roh.my.IMyAidlInterface
import com.roh.my.IResultCallback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvResult: TextView
    private lateinit var etN1: EditText
    private lateinit var etN2: EditText

    private val receiver = MyBroadCastReceiver(
        onBindRequested = ::bindAidlService,
        onUnbindRequested = ::unbindAidlService,
    )

    /** bindService() 호출에 성공해 unbindService() 를 해야 하는 상태인지. 중복 unbind 크래시를 막는다. */
    private var isBound = false
    private var aidlService: IMyAidlInterface? = null

    // 서버가 oneway 로 호출하는 콜백. 클라이언트의 Binder 스레드에서 실행되므로 UI 는 메인으로 넘긴다.
    private val resultCallback = object : IResultCallback.Stub() {
        override fun onResult(n1: Int, n2: Int, result: Int) {
            Log.d(TAG, "onResult on thread=${Thread.currentThread().name}")
            runOnUiThread { tvResult.text = "async: $n1 + $n2 = $result" }
        }
    }

    // 서버 프로세스가 죽으면 호출된다(클라이언트의 Binder 스레드).
    private val deathRecipient = IBinder.DeathRecipient {
        Log.e(TAG, "binderDied: 서버 프로세스 종료")
        runOnUiThread { tvStatus.text = "서버 프로세스 종료됨 (binderDied)" }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service == null) return
            Log.d(TAG, "onServiceConnected $name")
            val remote = IMyAidlInterface.Stub.asInterface(service)
            aidlService = remote
            try {
                service.linkToDeath(deathRecipient, 0)
                remote.registerCallback(resultCallback)
                val info = remote.serverInfo
                tvStatus.text = "연결됨\nclient pid=${Process.myPid()} / server pid=${info.pid} (${info.packageName})"
            } catch (e: RemoteException) {
                Log.e(TAG, "remote call failed", e)
            }
        }

        // 서버 프로세스가 비정상 종료됐을 때만 불린다(정상 unbind 에서는 불리지 않는다).
        // BIND_AUTO_CREATE 로 bind 중이면 시스템이 서비스를 다시 띄울 때 onServiceConnected 가 다시 온다.
        override fun onServiceDisconnected(name: ComponentName?) {
            Log.e(TAG, "onServiceDisconnected $name")
            aidlService = null
            tvStatus.text = "연결 끊김 (onServiceDisconnected) — 재연결 대기"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        tvStatus = findViewById(R.id.tv_status)
        tvResult = findViewById(R.id.tv_result)
        etN1 = findViewById(R.id.et_n1)
        etN2 = findViewById(R.id.et_n2)

        // 앱 내부 전용 Receiver: 다른 앱이 이 액션을 보내도 받지 않는다.
        ContextCompat.registerReceiver(
            this, receiver, MyBroadCastReceiver.intentFilter(), ContextCompat.RECEIVER_NOT_EXPORTED
        )

        findViewById<Button>(R.id.bt_bind).setOnClickListener {
            sendInternalBroadcast(MyBroadCastReceiver.ACTION_BIND)
        }
        findViewById<Button>(R.id.bt_unbind).setOnClickListener {
            sendInternalBroadcast(MyBroadCastReceiver.ACTION_UNBIND)
        }
        findViewById<Button>(R.id.bt_add).setOnClickListener { callAdd() }
        findViewById<Button>(R.id.bt_add_async).setOnClickListener { callAddAsync() }
        findViewById<Button>(R.id.bt_check).setOnClickListener { checkConnection() }
    }

    override fun onDestroy() {
        unbindAidlService()
        unregisterReceiver(receiver)
        super.onDestroy()
    }

    /** setPackage() 로 수신 앱을 우리 앱으로 한정한다(암시적 브로드캐스트 제한 회피 + 외부 유출 방지). */
    private fun sendInternalBroadcast(action: String) {
        sendBroadcast(Intent(action).setPackage(packageName))
    }

    private fun bindAidlService() {
        if (isBound) {
            Log.d(TAG, "already bound")
            return
        }
        // 다른 앱의 서비스는 "명시적" Intent 로만 bind 할 수 있다(Android 5.0+).
        val intent = Intent(ACTION_BIND_CALCULATOR).setPackage(SERVER_PACKAGE)
        isBound = try {
            bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            Log.e(TAG, "권한 없음", e)
            false
        }
        if (!isBound) {
            // false 여도 unbindService 는 호출해 연결 기록을 정리하는 것이 안전하다.
            runCatching { unbindService(connection) }
            tvStatus.text = "bind 실패: server 앱이 설치돼 있는지, 권한이 있는지 확인"
        } else {
            tvStatus.text = "bind 요청 중…"
        }
    }

    private fun unbindAidlService() {
        if (!isBound) {
            Log.d(TAG, "not bound — unbind 생략")
            return
        }
        aidlService?.let { remote ->
            try {
                remote.unregisterCallback(resultCallback)
                remote.asBinder().unlinkToDeath(deathRecipient, 0)
            } catch (e: RemoteException) {
                Log.w(TAG, "서버가 이미 종료됨", e)
            } catch (e: NoSuchElementException) {
                Log.w(TAG, "linkToDeath 되지 않은 binder", e)
            }
        }
        unbindService(connection)
        isBound = false
        aidlService = null
        tvStatus.text = "연결 안 됨 (unbind)"
    }

    private fun callAdd() {
        val remote = aidlService ?: return showNotConnected()
        val (n1, n2) = readInputs() ?: return
        // 동기 AIDL 호출은 서버가 응답할 때까지 호출 스레드를 막는다 → 메인 스레드를 피해 IO 에서 호출.
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { remote.add(n1, n2) }
            }
            result
                .onSuccess { tvResult.text = "sync: $n1 + $n2 = $it" }
                .onFailure {
                    Log.e(TAG, "add failed", it)
                    tvResult.text = "호출 실패: ${it.javaClass.simpleName}"
                }
        }
    }

    private fun callAddAsync() {
        val remote = aidlService ?: return showNotConnected()
        val (n1, n2) = readInputs() ?: return
        try {
            remote.addAsync(n1, n2) // oneway: 바로 반환된다. 결과는 resultCallback 으로 1초 뒤 도착.
            tvResult.text = "async 요청 보냄…"
        } catch (e: RemoteException) {
            Log.e(TAG, "addAsync failed", e)
        }
    }

    /** getRunningServices() 는 API 26 부터 폐기됐다. 연결 상태는 우리가 가진 Binder 로 판단한다. */
    private fun checkConnection() {
        val binder = aidlService?.asBinder()
        val alive = binder?.pingBinder() == true
        val msg = "isBound=$isBound, connected=${aidlService != null}, binderAlive=$alive"
        Log.d(TAG, "check: $msg")
        tvResult.text = msg
    }

    private fun readInputs(): Pair<Int, Int>? {
        val n1 = etN1.text.toString().toIntOrNull()
        val n2 = etN2.text.toString().toIntOrNull()
        if (n1 == null || n2 == null) {
            tvResult.text = "숫자를 입력하세요"
            return null
        }
        return n1 to n2
    }

    private fun showNotConnected() {
        tvResult.text = "먼저 bind 하세요"
    }

    companion object {
        private const val TAG = "AidlClient"
        private const val SERVER_PACKAGE = "com.roh.aidl.server"
        private const val ACTION_BIND_CALCULATOR = "com.roh.aidl.action.BIND_CALCULATOR"
    }
}
