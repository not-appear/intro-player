package com.saeid.introplayer

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.io.File

class MainActivity : ComponentActivity() {

    private var service by mutableStateOf<IntroPlayerService?>(null)
    private var hasPermission by mutableStateOf(false)
    private var bound = false
    private var serviceError by mutableStateOf<String?>(null)
    private var crashLog by mutableStateOf<String?>(null)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasPermission = results.values.any { it }
        if (hasPermission) {
            startAndBindService()
            service?.refreshSongs()
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            try {
                val svc = (binder as IntroPlayerService.LocalBinder).getService()
                service = svc
                if (hasPermission) svc.refreshSongs()
            } catch (e: Exception) {
                Log.e(TAG, "Service connect failed", e)
                serviceError = e.toString()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        crashLog = readCrashLog()
        hasPermission = hasAudioPermission()
        setContent {
            IntroPlayerApp(
                service = service,
                hasPermission = hasPermission,
                serviceError = serviceError,
                crashLog = crashLog,
                onRequestPermission = { requestAudioPermission() },
                onClearCrashLog = { clearCrashLog() }
            )
        }
        // Ask for the audio permission right away on first launch, once the
        // first frame is up, so the system prompt appears instead of the app
        // sitting silently on the permission screen.
        if (!hasPermission) {
            window.decorView.post { requestAudioPermission() }
        }
    }

    override fun onStart() {
        super.onStart()
        // The service is only needed once we may read the music library, so
        // start it only after the audio permission is granted. This keeps the
        // service (and its notification channel) out of the first-launch
        // startup path entirely.
        if (hasPermission) {
            startAndBindService()
        }
    }

    override fun onStop() {
        if (bound) {
            try {
                unbindService(connection)
            } catch (_: Exception) {
            }
            bound = false
        }
        super.onStop()
    }

    private fun startAndBindService() {
        if (bound) return
        try {
            val intent = Intent(this, IntroPlayerService::class.java)
            startService(intent)
            bound = bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            Log.e(TAG, "Could not start service", e)
            serviceError = e.toString()
            bound = false
        }
    }

    private fun audioPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    private fun hasAudioPermission(): Boolean =
        audioPermissions().any {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

    private fun requestAudioPermission() {
        try {
            permissionLauncher.launch(audioPermissions())
        } catch (e: Exception) {
            Log.e(TAG, "Permission request failed", e)
        }
    }

    private fun readCrashLog(): String? {
        return try {
            val f = File(filesDir, IntroPlayerApplication.CRASH_LOG)
            if (f.exists()) f.readText().take(8000) else null
        } catch (_: Exception) {
            null
        }
    }

    private fun clearCrashLog() {
        try {
            File(filesDir, IntroPlayerApplication.CRASH_LOG).delete()
        } catch (_: Exception) {
        }
        crashLog = null
    }

    companion object {
        private const val TAG = "IntroPlayer"
    }
}
