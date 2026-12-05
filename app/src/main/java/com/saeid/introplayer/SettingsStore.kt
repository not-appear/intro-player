package com.saeid.introplayer

import android.content.Context
import android.content.SharedPreferences

/**
 * Persists the two Intro Player settings, exactly like the Winamp Intro
 * Player plugin: where in the track the intro starts (percent) and how
 * long the intro plays (seconds).
 */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Start position as a percentage of the track length (0–90). */
    var startPercent: Int
        get() = prefs.getInt(KEY_START_PERCENT, DEFAULT_START_PERCENT)
            .coerceIn(MIN_START_PERCENT, MAX_START_PERCENT)
        set(value) {
            prefs.edit()
                .putInt(KEY_START_PERCENT, value.coerceIn(MIN_START_PERCENT, MAX_START_PERCENT))
                .apply()
        }

    /** How many seconds of the intro to play (5–60). */
    var playSeconds: Int
        get() = prefs.getInt(KEY_PLAY_SECONDS, DEFAULT_PLAY_SECONDS)
            .coerceIn(MIN_PLAY_SECONDS, MAX_PLAY_SECONDS)
        set(value) {
            prefs.edit()
                .putInt(KEY_PLAY_SECONDS, value.coerceIn(MIN_PLAY_SECONDS, MAX_PLAY_SECONDS))
                .apply()
        }

    companion object {
        const val PREFS_NAME = "intro_player"
        const val KEY_START_PERCENT = "start_percent"
        const val KEY_PLAY_SECONDS = "play_seconds"
        const val DEFAULT_START_PERCENT = 20
        const val DEFAULT_PLAY_SECONDS = 10
        const val MIN_START_PERCENT = 0
        const val MAX_START_PERCENT = 90
        const val MIN_PLAY_SECONDS = 5
        const val MAX_PLAY_SECONDS = 60
    }
}
