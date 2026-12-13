package com.nodex.gameportstudio

import android.app.Application
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

class GamePortApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val writer = StringWriter()
                error.printStackTrace(PrintWriter(writer))
                File(filesDir, "last-crash.txt").writeText(
                    "GamePort Studio crash\nThread: ${thread.name}\n\n${writer}"
                )
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
