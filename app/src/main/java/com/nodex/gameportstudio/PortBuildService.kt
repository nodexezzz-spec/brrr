package com.nodex.gameportstudio

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

/**
 * Runs the risky ROM analysis and TinyCC link in a separate Android process.
 * A native crash in the recompiler must not terminate the main app process.
 */
class PortBuildService : Service() {
    private lateinit var workerThread: HandlerThread
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        workerThread = HandlerThread("GamePortNativeBuild").apply { start() }
        messenger = Messenger(Handler(workerThread.looper) { request ->
            if (request.what == MSG_BUILD) runBuildRequest(request)
            true
        })
    }

    private fun runBuildRequest(request: Message) {
        val reply = request.replyTo
        fun send(what: Int, text: String) {
            try {
                Message.obtain(null, what).apply {
                    data = android.os.Bundle().apply { putString("result", text) }
                }.also { reply?.send(it) }
            } catch (_: Throwable) {}
        }

        try {
            File(filesDir, "gameport-native-status.txt").delete()
            File(filesDir, "gameport-native-status.txt").writeText("Preparando proceso nativo…")
            val romPath = request.data.getString("romPath")
                ?: error("No se recibió la ruta de la ROM.")
            val romName = request.data.getString("romName") ?: "game.gb"
            val romFile = File(romPath)
            require(romFile.isFile && romFile.length() >= 0x150) {
                "El archivo temporal de la ROM no existe o está incompleto."
            }
            val romBytes = romFile.readBytes()

            send(MSG_PROGRESS, "Preparando runtime y bibliotecas ARM64…")
            copyAssetTree("gameport_gbrt/include", File(filesDir, "gameport-gbrt/include"))
            copyAssetTree("gameport_cckit", File(filesDir, "gameport-cckit"))
            val linkLibraries = prepareLinkLibraries()

            send(MSG_PROGRESS, "Analizando la ROM y generando código C…")
            System.loadLibrary("gameport-native")
            val result = runGbRecompilerAndCompile(
                romBytes,
                romName,
                filesDir.absolutePath,
                assets,
                linkLibraries.absolutePath
            )
            send(MSG_RESULT, result)
        } catch (error: Throwable) {
            send(MSG_RESULT, "ERROR en el proceso aislado de compilación: ${error.javaClass.simpleName}: ${error.message ?: "sin detalle"}")
        }
    }

    private external fun runGbRecompilerAndCompile(
        rom: ByteArray,
        romName: String,
        filesPath: String,
        assetManager: android.content.res.AssetManager,
        nativeLibraryDir: String
    ): String

    private fun copyAssetTree(assetPath: String, destination: File) {
        val children = assets.list(assetPath) ?: emptyArray()
        if (children.isNotEmpty()) {
            if (!destination.exists()) destination.mkdirs()
            children.forEach { child -> copyAssetTree("$assetPath/$child", File(destination, child)) }
        } else {
            destination.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                FileOutputStream(destination).use { output -> input.copyTo(output) }
            }
        }
    }

    private fun prepareLinkLibraries(): File {
        val directory = File(filesDir, "gameport-link-libs").apply { mkdirs() }
        ZipFile(applicationInfo.sourceDir).use { apk ->
            listOf("libgameport-native.so", "libSDL2.so", "libzig.so").forEach { library ->
                val destination = File(directory, library)
                val entry = apk.getEntry("lib/arm64-v8a/$library")
                    ?: error("El APK de GamePort Studio no contiene lib/arm64-v8a/$library.")
                apk.getInputStream(entry).use { input ->
                    FileOutputStream(destination).use { output -> input.copyTo(output) }
                }
                if (library == "libzig.so") destination.setExecutable(true, true)
                require(destination.isFile && destination.length() > 4096) {
                    "No se pudo extraer la biblioteca ARM64 $library."
                }
            }
        }
        return directory
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        workerThread.quitSafely()
        super.onDestroy()
    }

    companion object {
        const val MSG_BUILD = 10
        const val MSG_PROGRESS = 11
        const val MSG_RESULT = 12
    }
}
