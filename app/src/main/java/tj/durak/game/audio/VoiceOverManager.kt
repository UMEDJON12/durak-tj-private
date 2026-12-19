package tj.durak.game.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import tj.durak.game.data.PrefsManager
import tj.durak.game.data.RussianSuitStyle
import tj.durak.game.data.VoiceOverMode
import tj.durak.game.engine.Card
import tj.durak.game.engine.Suit
import tj.durak.game.util.LocaleHelper
import java.util.ArrayDeque

/**
 * Sequential offline voice-over playback manager for Durak.TJ Voice Pack (216 + 42 ru_alt OGG Vorbis clips).
 * Ensures zero overlapping clips, supports Russian Folk suit style (ru_alt with fallback to ru),
 * respects VoiceOverMode and screen reader protection, and cleans up MediaPlayer resources properly.
 */
class VoiceOverManager(
    private val context: Context,
    private val isScreenReaderActiveProvider: () -> Boolean
) {
    private val appContext = context.applicationContext
    private val prefs = PrefsManager(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<String>()

    private val ruAltFiles: Set<String> by lazy {
        runCatching { appContext.assets.list("voice/ru_alt")?.toSet() ?: emptySet() }
            .getOrDefault(emptySet())
    }

    private var mediaPlayer: MediaPlayer? = null
    private var isPlaying = false
    private var isReleased = false

    private fun effectiveMode(): VoiceOverMode =
        prefs.getEffectiveVoiceOverMode(isScreenReaderActiveProvider())

    private fun currentLanguage(): String =
        LocaleHelper.resolveLanguageCode(prefs.languageCode)

    fun enqueueEvent(eventKey: String) {
        if (isReleased) return
        val mode = effectiveMode()
        if (mode == VoiceOverMode.OFF) return
        enqueueAssetKey(eventKey)
    }

    fun enqueueTrumpSuit(suit: Suit) {
        enqueueEvent("evt_trump_${suit.name.lowercase()}")
    }

    fun enqueueCard(card: Card) {
        if (isReleased) return
        if (effectiveMode() != VoiceOverMode.FULL) return
        enqueueAssetKey("card_${card.id.lowercase()}")
    }

    private fun resolveAssetPath(key: String): String {
        val lang = currentLanguage()
        val filename = "$key.ogg"
        if (lang == "ru" && prefs.russianSuitStyle == RussianSuitStyle.FOLK && filename in ruAltFiles) {
            return "voice/ru_alt/$filename"
        }
        return "voice/$lang/$filename"
    }

    private fun enqueueAssetKey(key: String) {
        val vol = prefs.voiceVolume / 100f
        if (vol <= 0.01f) return
        val assetPath = resolveAssetPath(key)
        mainHandler.post {
            if (isReleased) return@post
            if (queue.size >= 8) {
                queue.pollFirst()
            }
            queue.addLast(assetPath)
            if (!isPlaying) {
                playNext()
            }
        }
    }

    private fun playNext() {
        if (isReleased) return
        val nextPath = queue.pollFirst()
        if (nextPath == null) {
            isPlaying = false
            return
        }

        val vol = prefs.voiceVolume / 100f
        if (vol <= 0.01f || effectiveMode() == VoiceOverMode.OFF) {
            queue.clear()
            isPlaying = false
            return
        }

        isPlaying = true
        releasePlayerOnly()

        try {
            val afd = appContext.assets.openFd(nextPath)
            val mp = MediaPlayer()
            mediaPlayer = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            mp.setVolume(vol, vol)
            mp.setOnCompletionListener {
                releasePlayerOnly()
                playNext()
            }
            mp.setOnErrorListener { _, _, _ ->
                releasePlayerOnly()
                playNext()
                true
            }
            mp.prepare()
            mp.start()
        } catch (_: Exception) {
            releasePlayerOnly()
            playNext()
        }
    }

    fun pauseAndClear() {
        mainHandler.post {
            queue.clear()
            isPlaying = false
            releasePlayerOnly()
        }
    }

    fun release() {
        isReleased = true
        mainHandler.removeCallbacksAndMessages(null)
        queue.clear()
        isPlaying = false
        releasePlayerOnly()
    }

    private fun releasePlayerOnly() {
        runCatching {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        }
        mediaPlayer = null
    }
}
