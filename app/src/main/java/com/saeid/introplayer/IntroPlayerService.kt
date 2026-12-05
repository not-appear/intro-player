package com.saeid.introplayer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.MediaPlayer
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** UI state exposed to the Activity. */
data class PlayerState(
    val songs: List<Song> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val startPercent: Int = SettingsStore.DEFAULT_START_PERCENT,
    val playSeconds: Int = SettingsStore.DEFAULT_PLAY_SECONDS,
    /** Milliseconds played inside the current intro segment. */
    val introElapsedMs: Long = 0L,
    /** Length of one intro segment in milliseconds (playSeconds * 1000). */
    val introTotalMs: Long = SettingsStore.DEFAULT_PLAY_SECONDS * 1000L,
    val songsLoaded: Boolean = false
) {
    val currentSong: Song? get() = songs.getOrNull(currentIndex)
}

/**
 * Foreground service that owns the MediaPlayer. For each song it plays only
 * one intro segment — starting at [startPercent]% of the track and lasting
 * [playSeconds] seconds — then auto-advances to the next song, like the
 * Winamp Intro Player plugin.
 */
class IntroPlayerService : Service() {

    companion object {
        private const val TAG = "IntroPlayer"
        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ID = "intro_player_playback"
        const val ACTION_TOGGLE = "com.saeid.introplayer.TOGGLE"
        const val ACTION_NEXT = "com.saeid.introplayer.NEXT"
        const val ACTION_STOP = "com.saeid.introplayer.STOP"
        private const val TICK_MS = 250L
    }

    inner class LocalBinder : Binder() {
        fun getService(): IntroPlayerService = this@IntroPlayerService
    }

    private val binder = LocalBinder()
    private val settings by lazy { SettingsStore(this) }
    private val handler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(
        PlayerState(
            startPercent = settings.startPercent,
            playSeconds = settings.playSeconds,
            introTotalMs = settings.playSeconds * 1000L
        )
    )
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    /** Position (ms) where the current intro segment started. */
    private var introStartMs: Long = 0L
    private var preparedSongIndex: Int = -1

    private val tickRunnable = object : Runnable {
        override fun run() {
            val player = mediaPlayer
            val s = _state.value
            if (player != null && s.isPlaying && s.currentIndex >= 0) {
                val elapsed = (player.currentPosition - introStartMs).coerceAtLeast(0L)
                _state.value = s.copy(introElapsedMs = elapsed)
                if (elapsed >= s.playSeconds * 1000L) {
                    playNext()
                    return
                }
            }
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // A notification-channel failure must never kill the service (and
        // with it the whole app) at startup.
        try {
            createNotificationChannel()
        } catch (e: Exception) {
            Log.e(TAG, "Notification channel failed", e)
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> togglePlayPause()
            ACTION_NEXT -> playNext()
            ACTION_STOP -> stopPlayback()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        releasePlayer()
        super.onDestroy()
    }

    // ---- Public API used by the Activity ----

    /** (Re)loads the song list from MediaStore. Call after permission is granted. */
    fun refreshSongs() {
        val songs = try {
            loadSongs(this)
        } catch (e: SecurityException) {
            // Permission was revoked between check and query: treat as no songs.
            Log.w(TAG, "MediaStore query denied", e)
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "MediaStore query failed", e)
            emptyList()
        }
        val s = _state.value
        _state.value = s.copy(songs = songs, songsLoaded = true)
        if (s.currentIndex >= songs.size) {
            _state.value = _state.value.copy(currentIndex = -1, isPlaying = false)
        }
    }

    /** Starts the intro of the song at [index]. */
    fun playSongAt(index: Int) {
        val songs = _state.value.songs
        if (index !in songs.indices) return
        val song = songs[index]
        val s = _state.value
        val startMs = song.durationMs * s.startPercent / 100
        introStartMs = startMs
        preparedSongIndex = index
        releasePlayer()
        val player = MediaPlayer()
        mediaPlayer = player
        try {
            player.setDataSource(this, song.uri)
        } catch (e: Exception) {
            Log.w(TAG, "Cannot open ${song.title}", e)
            playNextFrom(index)
            return
        }
        player.setOnPreparedListener {
            it.seekTo(startMs.toInt())
            it.start()
            _state.value = _state.value.copy(
                currentIndex = index,
                isPlaying = true,
                introElapsedMs = 0L,
                introTotalMs = _state.value.playSeconds * 1000L
            )
            startForegroundWithNotification()
            handler.removeCallbacks(tickRunnable)
            handler.postDelayed(tickRunnable, TICK_MS)
        }
        player.setOnCompletionListener {
            // Track ended before the intro time ran out: move on.
            playNext()
        }
        player.setOnErrorListener { _, _, _ ->
            Log.w(TAG, "Playback error on ${song.title}, skipping")
            playNext()
            true
        }
        player.prepareAsync()
        // Show the new track immediately, even before preparation finishes.
        _state.value = _state.value.copy(currentIndex = index, introElapsedMs = 0L)
    }

    fun togglePlayPause() {
        val player = mediaPlayer
        val s = _state.value
        if (player == null || s.currentIndex < 0) {
            if (s.songs.isNotEmpty()) playSongAt(0) else return
            return
        }
        if (player.isPlaying) {
            player.pause()
            handler.removeCallbacks(tickRunnable)
            _state.value = s.copy(isPlaying = false)
            updateNotification()
        } else {
            player.start()
            _state.value = s.copy(isPlaying = true)
            handler.removeCallbacks(tickRunnable)
            handler.postDelayed(tickRunnable, TICK_MS)
            updateNotification()
        }
    }

    fun playNext() {
        val s = _state.value
        if (s.songs.isEmpty()) return
        val next = if (s.currentIndex < 0) 0 else (s.currentIndex + 1) % s.songs.size
        playSongAt(next)
    }

    fun playPrevious() {
        val s = _state.value
        if (s.songs.isEmpty()) return
        val prev = if (s.currentIndex <= 0) s.songs.size - 1 else s.currentIndex - 1
        playSongAt(prev)
    }

    /**
     * Sets the intro start position (percent of track). Applies live: if a
     * song is playing, the intro restarts from the new position.
     */
    fun setStartPercent(percent: Int) {
        val clamped = percent.coerceIn(
            SettingsStore.MIN_START_PERCENT,
            SettingsStore.MAX_START_PERCENT
        )
        settings.startPercent = clamped
        val s = _state.value
        _state.value = s.copy(startPercent = clamped)
        val player = mediaPlayer
        val song = s.currentSong
        if (player != null && song != null && s.currentIndex >= 0) {
            introStartMs = song.durationMs * clamped / 100
            try {
                player.seekTo(introStartMs.toInt())
            } catch (e: IllegalStateException) {
                Log.w(TAG, "seek failed", e)
            }
            _state.value = _state.value.copy(introElapsedMs = 0L)
        }
    }

    /** Sets the intro length in seconds. Applies live to the running segment. */
    fun setPlaySeconds(seconds: Int) {
        val clamped = seconds.coerceIn(
            SettingsStore.MIN_PLAY_SECONDS,
            SettingsStore.MAX_PLAY_SECONDS
        )
        settings.playSeconds = clamped
        _state.value = _state.value.copy(
            playSeconds = clamped,
            introTotalMs = clamped * 1000L
        )
    }

    /** Stops playback and stops the service. */
    fun stopPlayback() {
        handler.removeCallbacks(tickRunnable)
        releasePlayer()
        _state.value = _state.value.copy(isPlaying = false, introElapsedMs = 0L)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ---- Internals ----

    private fun playNextFrom(failedIndex: Int) {
        val s = _state.value
        if (s.songs.isEmpty()) return
        val next = (failedIndex + 1) % s.songs.size
        if (next == failedIndex) return
        playSongAt(next)
    }

    private fun releasePlayer() {
        mediaPlayer?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
            }
            it.release()
        }
        mediaPlayer = null
        preparedSongIndex = -1
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val s = _state.value
        val song = s.currentSong
        val title = song?.title ?: getString(R.string.app_name)
        val text = song?.artist ?: getString(R.string.now_playing)

        val toggleIntent = PendingIntent.getService(
            this, 0,
            Intent(this, IntroPlayerService::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val nextIntent = PendingIntent.getService(
            this, 1,
            Intent(this, IntroPlayerService::class.java).setAction(ACTION_NEXT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 2,
            Intent(this, IntroPlayerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val contentIntent = PendingIntent.getActivity(
            this, 3,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIcon = if (s.isPlaying) android.R.drawable.ic_media_pause
        else android.R.drawable.ic_media_play
        val toggleLabel = if (s.isPlaying) "Pause" else "Play"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .addAction(toggleIcon, toggleLabel, toggleIntent)
            .addAction(android.R.drawable.ic_media_next, "Next", nextIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.stop), stopIntent)
            .build()
    }

    private fun startForegroundWithNotification() {
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification())
    }
}
