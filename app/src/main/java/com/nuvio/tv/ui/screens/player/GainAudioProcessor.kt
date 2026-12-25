package com.nuvio.tv.ui.screens.player

import kotlin.math.tanh
import kotlin.math.sqrt
import kotlin.math.sign
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

private const val NIGHT_THRESHOLD = .063f
private const val NIGHT_RATIO = 4f
private const val NIGHT_MAKEUP = 2.5f
// About the loudness of a television programme.
private const val EQUAL_TARGET = .125f
// Below this it is silence: it must not be turned up.
private const val EQUAL_FLOOR = .008f

internal class GainAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var gainDb: Int = AUDIO_AMPLIFICATION_MIN_DB

    @Volatile
    private var gainScale: Float = 1f

    fun setGainDb(db: Int) {
        val clampedDb = db.coerceIn(AUDIO_AMPLIFICATION_MIN_DB, AUDIO_AMPLIFICATION_MAX_DB)
        gainDb = clampedDb
        gainScale = gainToLinearScale(clampedDb)
    }

    fun isGainEnabled(): Boolean {
        return gainDb != AUDIO_AMPLIFICATION_MIN_DB
    }

    /** Loudness followed by the night mode. */
    private var envelope = 0f
    private var release = 0f

    /** Mean square of the last seconds, and the gain that brings it to the target. */
    private var power = 0f
    private var equalGain = 1f
    private var slow = 0f
    private var drop = 0f
    private var rise = 0f

    /** Follows the loudness slowly, so that a whisper in a loud film stays a whisper. */
    private fun level(sample: Float): Float {
        val square = sample * sample
        if (square > EQUAL_FLOOR * EQUAL_FLOOR) power = square + slow * (power - square)
        if (power > 0f) {
            val wanted = (EQUAL_TARGET / sqrt(power)).coerceIn(.35f, 4f)
            equalGain = wanted + (if (wanted < equalGain) drop else rise) * (equalGain - wanted)
        }
        val out = sample * equalGain
        // Peaks are rounded off instead of cut.
        return if (abs(out) <= .9f) out else (.9f + .1f * tanh((abs(out) - .9f) / .1f)) * sign(out)
    }

    /** Always in the chain, so the night mode can be switched while a film plays. */
    private fun compress(sample: Float): Float {
        val level = abs(sample)
        envelope = if (level > envelope) level else level + release * (envelope - level)
        val gain = if (envelope > NIGHT_THRESHOLD) {
            (NIGHT_THRESHOLD + (envelope - NIGHT_THRESHOLD) / NIGHT_RATIO) / envelope
        } else {
            1f
        }
        return (sample * gain * NIGHT_MAKEUP).coerceIn(-1f, 1f)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val samplesPerSecond = inputAudioFormat.sampleRate * inputAudioFormat.channelCount
        // About 300 ms to come back up after a loud moment.
        release = if (samplesPerSecond > 0) exp(-1f / (.3f * samplesPerSecond)) else 0f
        envelope = 0f
        fun smoothing(seconds: Float) =
            if (samplesPerSecond > 0) exp(-1f / (seconds * samplesPerSecond)) else 0f
        slow = smoothing(3f)
        // Down fast when a film is too loud, up gently when it is too quiet.
        drop = smoothing(.3f)
        rise = smoothing(2f)
        power = EQUAL_TARGET * EQUAL_TARGET
        equalGain = 1f
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return

        val inputSize = inputBuffer.remaining()
        val outputBuffer = replaceOutputBuffer(inputSize)
        val scale = gainScale

        val night = NightMode.enabled
        val equal = NightMode.equal
        if (scale == 1f && !night && !equal) {
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> processPcm16(inputBuffer, outputBuffer, scale, night, equal)
            C.ENCODING_PCM_FLOAT -> processPcmFloat(inputBuffer, outputBuffer, scale, night, equal)
            else -> outputBuffer.put(inputBuffer)
        }

        outputBuffer.flip()
    }

    private fun processPcm16(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, scale: Float, night: Boolean, equal: Boolean) {
        inputBuffer.order(ByteOrder.nativeOrder())
        outputBuffer.order(ByteOrder.nativeOrder())

        while (inputBuffer.remaining() >= 2) {
            val sample = inputBuffer.short.toInt()
            var normalized = sample / 32768f
            if (equal) normalized = level(normalized)
            if (night) normalized = compress(normalized)
            val value = normalized * 32768f
            val amplified = (value * scale)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            outputBuffer.putShort(amplified.toShort())
        }

        if (inputBuffer.hasRemaining()) {
            outputBuffer.put(inputBuffer)
        }
    }

    private fun processPcmFloat(inputBuffer: ByteBuffer, outputBuffer: ByteBuffer, scale: Float, night: Boolean, equal: Boolean) {
        inputBuffer.order(ByteOrder.nativeOrder())
        outputBuffer.order(ByteOrder.nativeOrder())

        while (inputBuffer.remaining() >= 4) {
            val sample = inputBuffer.float
            var value = if (equal) level(sample) else sample
            if (night) value = compress(value)
            val amplified = (value * scale).coerceIn(-1f, 1f)
            outputBuffer.putFloat(amplified)
        }

        if (inputBuffer.hasRemaining()) {
            outputBuffer.put(inputBuffer)
        }
    }

    private fun gainToLinearScale(db: Int): Float {
        if (db == 0) return 1f
        return 10.0.pow(db / 20.0).toFloat()
    }
}
