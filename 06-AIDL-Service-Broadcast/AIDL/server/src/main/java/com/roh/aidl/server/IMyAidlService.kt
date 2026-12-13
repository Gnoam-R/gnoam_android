package com.roh.aidl.server

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.Process
import android.os.RemoteCallbackList
import android.os.RemoteException
import android.util.Log
import com.roh.my.IMyAidlInterface
import com.roh.my.IResultCallback
import com.roh.my.ServerInfo

/**
 * AIDL 인터페이스의 실제 구현을 제공하는 Bound Service.
 *
 * - 원격 호출은 메인 스레드가 아니라 서버 프로세스의 "Binder 스레드 풀"에서 실행된다.
 *   여러 클라이언트가 동시에 부를 수 있으므로 구현은 스레드 안전해야 한다.
 * - 콜백 목록은 RemoteCallbackList 로 관리한다. 클라이언트 프로세스가 죽으면 자동으로 제거되고,
 *   프로세스 경계를 넘어 온 Binder 의 동일성(같은 클라이언트인지)을 올바르게 비교해 준다.
 */
class IMyAidlService : Service() {

    private val callbacks = RemoteCallbackList<IResultCallback>()

    private val binder = object : IMyAidlInterface.Stub() {
        override fun add(n1: Int, n2: Int): Int {
            Log.d(TAG, "add($n1, $n2) on thread=${Thread.currentThread().name}")
            return n1 + n2
        }

        override fun getServerInfo(): ServerInfo = ServerInfo(Process.myPid(), packageName)

        override fun registerCallback(cb: IResultCallback?) {
            cb?.let { callbacks.register(it) }
        }

        override fun unregisterCallback(cb: IResultCallback?) {
            cb?.let { callbacks.unregister(it) }
        }

        override fun addAsync(n1: Int, n2: Int) {
            Log.d(TAG, "addAsync($n1, $n2) on thread=${Thread.currentThread().name}")
            Thread.sleep(1_000) // 오래 걸리는 작업 흉내. oneway 라서 클라이언트는 기다리지 않는다.
            notifyResult(n1, n2, n1 + n2)
        }
    }

    // beginBroadcast()는 동시에 두 번 호출할 수 없으므로 동기화한다.
    private fun notifyResult(n1: Int, n2: Int, result: Int) = synchronized(callbacks) {
        val count = callbacks.beginBroadcast()
        try {
            for (i in 0 until count) {
                try {
                    callbacks.getBroadcastItem(i).onResult(n1, n2, result)
                } catch (e: RemoteException) {
                    Log.w(TAG, "callback failed (client gone?)", e)
                }
            }
        } finally {
            callbacks.finishBroadcast()
        }
    }

    override fun onBind(intent: Intent): IBinder {
        Log.d(TAG, "onBind pid=${Process.myPid()}")
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.d(TAG, "onUnbind")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy")
        callbacks.kill()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AidlServer"
    }
}
