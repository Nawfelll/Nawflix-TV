package com.nuvio.tv.core.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import android.view.KeyEvent
import com.nuvio.tv.R

/**
 * UI sounds built from the SND01 kit (https://snd.dev) by scripts/build_ui_sounds.ps1, intro from
 * Mixkit (https://mixkit.co) by scripts/build_intro_sound.ps1. One tiny
 * [SoundPool] driven from the activity's key dispatch so every screen gets sound without
 * touching individual components. Muted automatically during playback.
 */
object UiSounds {
    enum class Cue(val rawRes: IntArray, val volume: Float, val minGapMs: Long) {
        // Several takes for the most repeated cue, so holding a direction does not sound mechanical.
        MOVE(
            intArrayOf(R.raw.ui_move_1, R.raw.ui_move_2, R.raw.ui_move_3, R.raw.ui_move_4, R.raw.ui_move_5),
            0.11f,
            55L,
        ),
        TAB(intArrayOf(R.raw.ui_tab), 0.16f, 80L),
        SELECT(intArrayOf(R.raw.ui_select), 0.28f, 120L),
        BACK(intArrayOf(R.raw.ui_back), 0.18f, 150L),
    }

    private const val PREFS = "nawflix_audio"
    private const val KEY_ENABLED = "ui_sounds"
    private const val INTRO_VOLUME = 0.5f

    @Volatile
    var enabled: Boolean = true
        private set

    /** Set by the scaffold: true while the video player owns the screen. */
    @Volatile
    var suspended: Boolean = false

    /** Set by the scaffold: true while focus is in the top navigation bar. */
    @Volatile
    var inTopBar: Boolean = false

    private val player = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var pool: SoundPool? = null
    private val ids = HashMap<Cue, IntArray>()
    private val lastTake = HashMap<Cue, Int>()
    private val lastPlayed = HashMap<Cue, Long>()
    private var introId = 0
    private val loaded = HashSet<Int>()
    private var introRequested = false

    fun init(context: Context) {
        if (pool != null) return
        val app = context.applicationContext
        enabled = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)
        val sp = SoundPool.Builder()
            .setMaxStreams(3)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        sp.setOnLoadCompleteListener { _, sampleId, status ->
            if (status != 0) return@setOnLoadCompleteListener
            val playIntroNow = synchronized(this) {
                loaded += sampleId
                sampleId == introId && introRequested
            }
            if (playIntroNow) sp.play(sampleId, INTRO_VOLUME, INTRO_VOLUME, 1, 0, 1f)
        }
        Cue.values().forEach { cue ->
            ids[cue] = IntArray(cue.rawRes.size) { sp.load(app, cue.rawRes[it], 1) }
        }
        introId = sp.load(app, R.raw.nawflix_intro_chime, 1)
        pool = sp
    }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, value).apply()
    }

    fun play(cue: Cue) {
        if (!enabled || suspended) return
        val sp = pool ?: return
        val takes = ids[cue] ?: return
        val now = SystemClock.uptimeMillis()
        if (now - (lastPlayed[cue] ?: 0L) < cue.minGapMs) return
        lastPlayed[cue] = now
        var take = takes.indices.random()
        if (takes.size > 1 && take == lastTake[cue]) take = (take + 1) % takes.size
        lastTake[cue] = take
        val id = takes[take]
        synchronized(this) { if (id !in loaded) return }
        // A call to the audio server: a couple of milliseconds the key press does not have to wait for.
        player.execute { sp.play(id, cue.volume, cue.volume, 1, 0, 1f) }
    }

    /** Plays the intro now, or as soon as the sample has finished loading. */
    fun playIntro() {
        if (!enabled) return
        val sp = pool ?: return
        val ready = synchronized(this) {
            introRequested = true
            introId in loaded
        }
        if (ready) sp.play(introId, INTRO_VOLUME, INTRO_VOLUME, 1, 0, 1f)
    }

    /** Maps a remote key press to a cue. Called from Activity.dispatchKeyEvent. */
    fun onKey(event: KeyEvent) {
        if (event.action != KeyEvent.ACTION_DOWN) return
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT ->
                play(if (inTopBar) Cue.TAB else Cue.MOVE)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> play(Cue.MOVE)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                if (event.repeatCount == 0) play(Cue.SELECT)
            KeyEvent.KEYCODE_BACK -> if (event.repeatCount == 0) play(Cue.BACK)
        }
    }
}
