package com.nuvio.tv.ui.screens.player

import android.content.Context

/** Night mode: quiet voices come up, explosions and loud music come down. Kept from one film to the next. */
internal object NightMode {
    private const val FILE = "nawflix_night"
    private const val KEY = "enabled"

    private const val EQUAL_KEY = "equal_volume"
    private const val MPV_NIGHT = "acompressor=threshold=0.089:ratio=3:attack=10:release=600:makeup=1.8,alimiter=limit=0.9:level=disabled"
    private const val MPV_EQUAL = "loudnorm=I=-16:TP=-1.5:LRA=11,aresample=48000"

    /** Every film at the same loudness. On until turned off. */
    @Volatile
    var equal: Boolean = true
        private set

    /** For libmpv; ExoPlayer goes through [GainAudioProcessor], which does the same. */
    val mpvFilter: String
        get() {
            val filters = listOfNotNull(MPV_EQUAL.takeIf { equal }, MPV_NIGHT.takeIf { enabled })
            return if (filters.isEmpty()) "" else "lavfi=[${filters.joinToString(",")}]"
        }

    fun toggleEqual(context: Context) {
        equal = !equal
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(EQUAL_KEY, equal).apply()
    }

    @Volatile
    var enabled: Boolean = false
        private set

    fun load(context: Context) {
        enabled = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY, false)
        equal = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(EQUAL_KEY, true)
    }

    fun toggle(context: Context) {
        enabled = !enabled
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply()
    }
}
