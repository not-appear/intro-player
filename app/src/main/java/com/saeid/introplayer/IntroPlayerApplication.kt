package com.saeid.introplayer

import android.app.Application
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Installs a global uncaught-exception handler that writes the full crash
 * stack trace to a file (filesDir/crash.log) before the process dies, so a
 * startup crash can be diagnosed from the device instead of guessing.
 * The log is shown on the next launch so it can be copied and shared.
 */
class IntroPlayerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashHandler()
    }

    private fun installCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val sb = StringBuilder()
                sb.append("=== Intro Player crash ===\n")
                sb.append("time: ").append(ts).append("\n")
                sb.append("device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                    .append(" Android ").append(Build.VERSION.RELEASE)
                    .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
                sb.append("app: 1.0.1\n")
                sb.append("thread: ").append(thread.name).append("\n\n")
                sb.append(Log.getStackTraceString(throwable))
                sb.append("\n")
                File(filesDir, CRASH_LOG).appendText(sb.toString())
            } catch (_: Exception) {
                // Never let the crash reporter itself throw.
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        const val CRASH_LOG = "crash.log"
    }
}
