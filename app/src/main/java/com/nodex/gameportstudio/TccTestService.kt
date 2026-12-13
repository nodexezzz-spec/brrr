package com.nodex.gameportstudio

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger

/**
 * Runs TinyCC in :tcc. Messenger provides real cross-process IPC; a local
 * Binder implementation cannot be cast across an Android process boundary.
 */
class TccTestService : Service() {
    private var loadError: String? = null
    private lateinit var messenger: Messenger

    private val handler = Handler(Looper.getMainLooper()) { message ->
        if (message.what == MSG_RUN_SMOKE_TEST) {
            val result = try {
                loadError?.let { "ERROR cargando TinyCC en proceso separado: $it" }
                    ?: runTccSmokeTest(assets, message.data.getString("filesPath") ?: filesDir.absolutePath)
            } catch (e: Throwable) {
                "ERROR en el proceso TinyCC: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
            }
            try {
                Message.obtain(null, MSG_SMOKE_TEST_RESULT).apply {
                    data = android.os.Bundle().apply { putString("result", result) }
                }.also { message.replyTo?.send(it) }
            } catch (_: Throwable) {}
        }
        true
    }

    private external fun runTccSmokeTest(assetManager: android.content.res.AssetManager, filesPath: String): String

    override fun onCreate() {
        super.onCreate()
        messenger = Messenger(handler)
        try {
            System.loadLibrary("gameport-native")
        } catch (e: Throwable) {
            loadError = "${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
        }
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    companion object {
        const val MSG_RUN_SMOKE_TEST = 1
        const val MSG_SMOKE_TEST_RESULT = 2
    }
}
