package com.nodex.gameportstudio

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger

/**
 * Runs TinyCC smoke tests off the UI thread and in a separate process.
 */
class TccTestService : Service() {
    private var loadError: String? = null
    private lateinit var workerThread: HandlerThread
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        try {
            System.loadLibrary("gameport-tcc-smoke")
        } catch (e: Throwable) {
            loadError = "${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
        }
        workerThread = HandlerThread("GamePortTinyCCSmokeTest").apply { start() }
        messenger = Messenger(Handler(workerThread.looper) { message ->
            if (message.what == MSG_RUN_SMOKE_TEST) {
                val reply = message.replyTo
                send(reply, MSG_SMOKE_TEST_PROGRESS, "Preparando TinyCC ARM64…")
                val result = try {
                    loadError?.let { "ERROR cargando TinyCC en proceso separado: $it" }
                        ?: runTccSmokeTest(assets, message.data.getString("filesPath") ?: filesDir.absolutePath)
                } catch (e: Throwable) {
                    "ERROR en el proceso TinyCC: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
                }
                send(reply, MSG_SMOKE_TEST_RESULT, result)
            }
            true
        })
    }

    private fun send(reply: Messenger?, what: Int, result: String) {
        try {
            Message.obtain(null, what).apply {
                data = android.os.Bundle().apply { putString("result", result) }
            }.also { reply?.send(it) }
        } catch (_: Throwable) {}
    }

    private external fun runTccSmokeTest(assetManager: android.content.res.AssetManager, filesPath: String): String

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        workerThread.quitSafely()
        super.onDestroy()
    }

    companion object {
        const val MSG_RUN_SMOKE_TEST = 1
        const val MSG_SMOKE_TEST_PROGRESS = 2
        const val MSG_SMOKE_TEST_RESULT = 3
    }
}
