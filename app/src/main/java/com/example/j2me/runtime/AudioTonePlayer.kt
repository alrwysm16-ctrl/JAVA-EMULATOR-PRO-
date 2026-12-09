package com.example.j2me.runtime

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import java.util.WeakHashMap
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
    private val activeTracks = Collections.synchronizedSet(HashSet<AudioTrack>())

    fun playTone(note: Int, durationMs: Int, volume: Int) {
        if (!soundEnabled || volumePercent <= 0 || durationMs <= 0) return
        val clampedDuration = durationMs.coerceIn(20, 2000)
        val freq = 440.0 * 2.0.pow((note - 69) / 12.0)
        val effectiveVol = ((volume.coerceIn(0, 100) / 100f) * (volumePercent / 100f)).coerceIn(0f, 1f)
        if (effectiveVol <= 0.01f) return

        scope.launch(Dispatchers.IO) {
            var track: AudioTrack? = null
            try {
                val numSamples = (sampleRate * (clampedDuration / 1000.0)).toInt().coerceAtLeast(1)
                val samples = ShortArray(numSamples)
                val fadeSamples = (numSamples * 0.15).toInt().coerceAtLeast(1)

                for (i in 0 until numSamples) {
                    val t = i.toDouble() / sampleRate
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

                track = AudioTrack.Builder()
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

                activeTracks.add(track)
                track.write(samples, 0, samples.size)
                track.play()
                delay(clampedDuration.toLong() + 40L)
            } catch (_: Throwable) {
                // Safe no-op in headless/JVM tests
            } finally {
                track?.let { t ->
                    activeTracks.remove(t)
                    runCatching {
                        t.stop()
                        t.release()
                    }
                }
            }
        }
    }

    fun releaseAll() {
        val copy = activeTracks.toList()
        activeTracks.clear()
        copy.forEach { t ->
            runCatching {
                t.stop()
                t.release()
            }
        }
    }
}

class MmapiAudioManager(
    private val cacheDir: File,
    val tonePlayer: AudioTonePlayer
) {
    private val activePlayers = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<MediaPlayer, Boolean>()))
    private val tempFiles = Collections.synchronizedList(mutableListOf<File>())

    fun createMediaPlayerForBytes(data: ByteArray, contentType: String?): MediaPlayer? {
        if (data.isEmpty()) return null
        return runCatching {
            val ext = when {
                contentType?.contains("midi", true) == true || contentType?.contains("mid", true) == true -> "mid"
                contentType?.contains("wav", true) == true -> "wav"
                contentType?.contains("amr", true) == true -> "amr"
                contentType?.contains("mp3", true) == true || contentType?.contains("mpeg", true) == true -> "mp3"
                contentType?.contains("tone", true) == true -> "jts"
                data.size >= 4 && data[0] == 'M'.code.toByte() && data[1] == 'T'.code.toByte() -> "mid"
                data.size >= 4 && data[0] == 'R'.code.toByte() && data[1] == 'I'.code.toByte() -> "wav"
                else -> "mid"
            }
            val audioDir = File(cacheDir, "j2me_audio").apply { mkdirs() }
            val temp = File.createTempFile("mmapi_", ".$ext", audioDir)
            FileOutputStream(temp).use { it.write(data) }
            tempFiles.add(temp)

            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(temp.absolutePath)
                prepare()
            }
            activePlayers.add(mp)
            applyGlobalVolume(mp)
            mp
        }.getOrNull()
    }

    fun applyGlobalVolume(mp: MediaPlayer, localLevel: Int = 100) {
        val enabled = tonePlayer.soundEnabled && tonePlayer.musicEnabled
        val vol = if (!enabled) 0f else ((tonePlayer.volumePercent / 100f) * (localLevel.coerceIn(0, 100) / 100f)).coerceIn(0f, 1f)
        runCatching { mp.setVolume(vol, vol) }
    }

    fun refreshVolumes() {
        val snapshot = synchronized(activePlayers) { activePlayers.toList() }
        snapshot.forEach { applyGlobalVolume(it) }
    }

    fun pauseAll() {
        val snapshot = synchronized(activePlayers) { activePlayers.toList() }
        snapshot.forEach { mp ->
            runCatching {
                if (mp.isPlaying) mp.pause()
            }
        }
    }

    fun releasePlayer(mp: MediaPlayer?) {
        if (mp == null) return
        activePlayers.remove(mp)
        runCatching {
            if (mp.isPlaying) mp.stop()
        }
        runCatching { mp.release() }
    }

    fun releaseAll() {
        val snapshot = synchronized(activePlayers) { activePlayers.toList() }
        activePlayers.clear()
        snapshot.forEach { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
            }
            runCatching { mp.release() }
        }
        tonePlayer.releaseAll()
        val filesCopy = synchronized(tempFiles) { tempFiles.toList().also { tempFiles.clear() } }
        filesCopy.forEach { runCatching { it.delete() } }
    }
}
