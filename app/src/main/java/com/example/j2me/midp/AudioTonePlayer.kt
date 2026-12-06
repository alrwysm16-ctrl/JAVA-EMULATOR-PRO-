package com.example.j2me.midp

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

class AudioTonePlayer(private val scope: CoroutineScope) {

    @Volatile
    var soundEnabled: Boolean = true

    @Volatile
    var musicEnabled: Boolean = true

    @Volatile
    var volumePercent: Int = 80 // 0..100

    private val sampleRate = 22050

    fun playTone(note: Int, durationMs: Int, volume: Int) {
        if (!soundEnabled || volumePercent <= 0 || durationMs <= 0) return
        val clampedDuration = durationMs.coerceIn(20, 2000)
        // MIDI note 69 = A4 = 440Hz
        val freq = 440.0 * 2.0.pow((note - 69) / 12.0)
        val effectiveVol = ((volume.coerceIn(0, 100) / 100f) * (volumePercent / 100f)).coerceIn(0f, 1f)
        if (effectiveVol <= 0.01f) return

        scope.launch(Dispatchers.IO) {
            try {
                val numSamples = (sampleRate * (clampedDuration / 1000.0)).toInt().coerceAtLeast(1)
                val samples = ShortArray(numSamples)
                val fadeSamples = (numSamples * 0.15).toInt().coerceAtLeast(1)

                for (i in 0 until numSamples) {
                    val t = i.toDouble() / sampleRate
                    // Retro square-ish harmonic blend for authentic J2ME chiptune feel
                    val wave = 0.7 * sin(2.0 * PI * freq * t) + 0.3 * sin(6.0 * PI * freq * t)
                    var env = 1.0
                    if (i < fadeSamples) env = i.toDouble() / fadeSamples
                    else if (i > numSamples - fadeSamples) env = (numSamples - i).toDouble() / fadeSamples
                    samples[i] = (wave * env * effectiveVol * 14000).toInt().toShort()
                }

                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(samples.size * 2)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(samples, 0, samples.size)
                track.play()
                kotlinx.coroutines.delay(clampedDuration.toLong() + 40L)
                runCatching {
                    track.stop()
                    track.release()
                }
            } catch (_: Throwable) {
                // Safe no-op if audio device is unavailable (e.g., unit tests)
            }
        }
    }
}
