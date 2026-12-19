package tj.durak.game.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import tj.durak.game.data.PrefsManager
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

enum class SoundEffect {
    DEAL,
    PLAY_CARD,
    DEFEND_CARD,
    TRANSFER,
    TAKE,
    BITO,
    WIN,
    LOSE,
    DRAW,
    YOUR_TURN
}

class SoundManager(private val context: Context) {

    private val prefs = PrefsManager(context)
    private val executor = Executors.newSingleThreadExecutor()
    private val sampleRate = 22050
    private val cache = mutableMapOf<SoundEffect, ShortArray>()

    fun play(effect: SoundEffect) {
        if (!prefs.soundEnabled) return
        val volume = prefs.soundVolume / 100f
        if (volume <= 0.01f) return

        executor.execute {
            runCatching {
                val pcm = cache.getOrPut(effect) { synthesize(effect) }
                playPcm(pcm, volume)
            }
        }
    }

    fun vibrateLight() {
        if (!prefs.vibrationEnabled) return
        vibrate(25L, 80)
    }

    fun vibrateMedium() {
        if (!prefs.vibrationEnabled) return
        vibrate(55L, 140)
    }

    private fun vibrate(durationMs: Long, amplitude: Int) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            if (!vibrator.hasVibrator()) return
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
        }
    }

    private fun playPcm(samples: ShortArray, volume: Float) {
        val byteCount = samples.size * 2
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
            .setBufferSizeInBytes(byteCount)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        track.setVolume(volume)
        track.write(samples, 0, samples.size)
        track.play()
        // Wait for playback completion before releasing
        val durationMs = (samples.size * 1000L) / sampleRate + 35L
        Thread.sleep(durationMs)
        track.stop()
        track.release()
    }

    private fun synthesize(effect: SoundEffect): ShortArray {
        return when (effect) {
            SoundEffect.DEAL -> makeCardFlick(0.08, 1200.0, 0.55)
            SoundEffect.PLAY_CARD -> makeCardFlick(0.09, 650.0, 0.72)
            SoundEffect.DEFEND_CARD -> makeCardFlick(0.10, 920.0, 0.75)
            SoundEffect.TRANSFER -> makeSequence(listOf(523.25 to 0.08, 783.99 to 0.12), 0.55)
            SoundEffect.TAKE -> makeSweep(0.24, 420.0, 180.0, 0.55)
            SoundEffect.BITO -> makeChord(listOf(392.0, 493.88, 587.33), 0.24, 0.45)
            SoundEffect.WIN -> makeSequence(
                listOf(523.25 to 0.11, 659.25 to 0.11, 783.99 to 0.12, 1046.5 to 0.26), 0.55
            )
            SoundEffect.LOSE -> makeSequence(
                listOf(392.0 to 0.15, 349.23 to 0.15, 311.13 to 0.28), 0.50
            )
            SoundEffect.DRAW -> makeSequence(listOf(440.0 to 0.14, 440.0 to 0.18), 0.45)
            SoundEffect.YOUR_TURN -> makeTone(880.0, 0.11, 0.35)
        }
    }

    private fun makeCardFlick(durationSec: Double, centerFreq: Double, gain: Double): ShortArray {
        val count = (sampleRate * durationSec).toInt()
        val out = ShortArray(count)
        val rnd = Random(centerFreq.toInt())
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 36.0) * sin(PI * (i.toDouble() / count))
            val thump = sin(2.0 * PI * centerFreq * exp(-t * 8.0) * t)
            val noise = (rnd.nextDouble() * 2.0 - 1.0) * 0.45
            val v = (thump * 0.55 + noise) * env * gain
            out[i] = (v.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun makeTone(freq: Double, durationSec: Double, gain: Double): ShortArray {
        val count = (sampleRate * durationSec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val attack = (i.toDouble() / (sampleRate * 0.01)).coerceAtMost(1.0)
            val decay = exp(-t * 14.0)
            val v = sin(2.0 * PI * freq * t) * attack * decay * gain
            out[i] = (v.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun makeSweep(durationSec: Double, startFreq: Double, endFreq: Double, gain: Double): ShortArray {
        val count = (sampleRate * durationSec).toInt()
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val frac = i.toDouble() / count
            val freq = startFreq + (endFreq - startFreq) * frac
            phase += 2.0 * PI * freq / sampleRate
            val env = sin(PI * frac) * exp(-frac * 2.5)
            val v = sin(phase) * env * gain
            out[i] = (v.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun makeChord(freqs: List<Double>, durationSec: Double, gain: Double): ShortArray {
        val count = (sampleRate * durationSec).toInt()
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 9.0) * (i.toDouble() / (sampleRate * 0.015)).coerceAtMost(1.0)
            var sum = 0.0
            for (f in freqs) sum += sin(2.0 * PI * f * t)
            val v = (sum / freqs.size) * env * gain
            out[i] = (v.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun makeSequence(notes: List<Pair<Double, Double>>, gain: Double): ShortArray {
        val parts = notes.map { (f, d) -> makeTone(f, d, gain) }
        val total = parts.sumOf { it.size }
        val out = ShortArray(total)
        var pos = 0
        for (p in parts) {
            p.copyInto(out, pos)
            pos += p.size
        }
        return out
    }

    fun release() {
        executor.shutdownNow()
    }
}
