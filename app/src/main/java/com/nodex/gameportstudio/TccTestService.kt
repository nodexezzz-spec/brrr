package com.nodex.gameportstudio

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder

/** Runs TinyCC outside the UI process so native crashes cannot take down the app. */
class TccTestService : Service() {
    private val binder = LocalBinder()
    private var loadError: String? = null

    inner class LocalBinder : Binder() {
        fun runSmokeTest(filesPath: String): String {
            loadError?.let { return "ERROR cargando TinyCC en proceso separado: $it" }
            return runTccSmokeTest(assets, filesPath)
        }
    }

    private external fun runTccSmokeTest(assetManager: android.content.res.AssetManager, filesPath: String): String

    override fun onCreate() {
        super.onCreate()
        try {
            System.loadLibrary("gameport-native")
        } catch (e: Throwable) {
            loadError = "${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
