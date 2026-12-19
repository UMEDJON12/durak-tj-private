package tj.durak.game.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import tj.durak.game.engine.GameRules
import tj.durak.game.engine.HandSortMode

enum class TableTheme {
    GREEN,
    BLUE,
    BURGUNDY,
    LIGHT
}

enum class CardSizeOption(val scale: Float) {
    NORMAL(1.0f),
    LARGE(1.22f),
    XLARGE(1.42f)
}

enum class AnimationSpeed(val durationMultiplier: Float) {
    SMOOTH(1.0f),
    FAST(0.45f),
    OFF(0.0f)
}

enum class BotSpeed(val delayMs: Long, val accessibleDelayMs: Long) {
    SLOW(1500L, 2600L),
    MEDIUM(950L, 2000L),
    FAST(450L, 1400L)
}

enum class SpeechVerbosity {
    CONCISE,
    DETAILED
}

enum class VoiceOverMode {
    OFF,
    EVENTS_ONLY,
    FULL
}

enum class RussianSuitStyle {
    CLASSIC,
    FOLK
}

class PrefsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("durak_tj_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    var languageCode: String
        get() = prefs.getString(KEY_LANG, "auto") ?: "auto"
        set(value) = prefs.edit().putString(KEY_LANG, value).apply()

    var tableTheme: TableTheme
        get() = runCatching { TableTheme.valueOf(prefs.getString(KEY_THEME, TableTheme.GREEN.name)!!) }
            .getOrDefault(TableTheme.GREEN)
        set(value) = prefs.edit().putString(KEY_THEME, value.name).apply()

    var highContrastMode: Boolean
        get() = prefs.getBoolean(KEY_HIGH_CONTRAST, false)
        set(value) {
            prefs.edit().putBoolean(KEY_HIGH_CONTRAST, value).apply()
            if (value) {
                fourColorDeck = true
            }
        }

    var fourColorDeck: Boolean
        get() = prefs.getBoolean(KEY_FOUR_COLOR, false)
        set(value) = prefs.edit().putBoolean(KEY_FOUR_COLOR, value).apply()

    var cardSize: CardSizeOption
        get() = runCatching { CardSizeOption.valueOf(prefs.getString(KEY_CARD_SIZE, CardSizeOption.NORMAL.name)!!) }
            .getOrDefault(CardSizeOption.NORMAL)
        set(value) = prefs.edit().putString(KEY_CARD_SIZE, value.name).apply()

    var handSortMode: HandSortMode
        get() = runCatching { HandSortMode.valueOf(prefs.getString(KEY_SORT_MODE, HandSortMode.BY_RANK.name)!!) }
            .getOrDefault(HandSortMode.BY_RANK)
        set(value) = prefs.edit().putString(KEY_SORT_MODE, value.name).apply()

    var playableCardsFirst: Boolean
        get() = prefs.getBoolean(KEY_PLAYABLE_FIRST, true)
        set(value) = prefs.edit().putBoolean(KEY_PLAYABLE_FIRST, value).apply()

    var russianSuitStyle: RussianSuitStyle
        get() = runCatching {
            RussianSuitStyle.valueOf(prefs.getString(KEY_RU_SUIT_STYLE, RussianSuitStyle.CLASSIC.name)!!)
        }.getOrDefault(RussianSuitStyle.CLASSIC)
        set(value) = prefs.edit().putString(KEY_RU_SUIT_STYLE, value.name).apply()

    var animationSpeed: AnimationSpeed
        get() = runCatching { AnimationSpeed.valueOf(prefs.getString(KEY_ANIM_SPEED, AnimationSpeed.SMOOTH.name)!!) }
            .getOrDefault(AnimationSpeed.SMOOTH)
        set(value) = prefs.edit().putString(KEY_ANIM_SPEED, value.name).apply()

    var botSpeed: BotSpeed
        get() = runCatching { BotSpeed.valueOf(prefs.getString(KEY_BOT_SPEED, BotSpeed.MEDIUM.name)!!) }
            .getOrDefault(BotSpeed.MEDIUM)
        set(value) = prefs.edit().putString(KEY_BOT_SPEED, value.name).apply()

    var confirmMove: Boolean
        get() = prefs.getBoolean(KEY_CONFIRM_MOVE, false)
        set(value) = prefs.edit().putBoolean(KEY_CONFIRM_MOVE, value).apply()

    var speechVerbosity: SpeechVerbosity
        get() = runCatching { SpeechVerbosity.valueOf(prefs.getString(KEY_VERBOSITY, SpeechVerbosity.DETAILED.name)!!) }
            .getOrDefault(SpeechVerbosity.DETAILED)
        set(value) = prefs.edit().putString(KEY_VERBOSITY, value.name).apply()

    var soundEnabled: Boolean
        get() = prefs.getBoolean(KEY_SOUND_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SOUND_ENABLED, value).apply()

    var soundVolume: Int
        get() = prefs.getInt(KEY_SOUND_VOLUME, 80).coerceIn(0, 100)
        set(value) = prefs.edit().putInt(KEY_SOUND_VOLUME, value.coerceIn(0, 100)).apply()

    var voiceOverModeExplicit: VoiceOverMode?
        get() {
            val raw = prefs.getString(KEY_VOICE_MODE, null) ?: return null
            return runCatching { VoiceOverMode.valueOf(raw) }.getOrNull()
        }
        set(value) {
            if (value == null) {
                prefs.edit().remove(KEY_VOICE_MODE).apply()
            } else {
                prefs.edit().putString(KEY_VOICE_MODE, value.name).apply()
            }
        }

    fun getEffectiveVoiceOverMode(isScreenReaderActive: Boolean): VoiceOverMode {
        voiceOverModeExplicit?.let { return it }
        return if (isScreenReaderActive) VoiceOverMode.OFF else VoiceOverMode.EVENTS_ONLY
    }

    var voiceVolume: Int
        get() = prefs.getInt(KEY_VOICE_VOLUME, 85).coerceIn(0, 100)
        set(value) = prefs.edit().putInt(KEY_VOICE_VOLUME, value.coerceIn(0, 100)).apply()

    var vibrationEnabled: Boolean
        get() = prefs.getBoolean(KEY_VIBRATION_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_VIBRATION_ENABLED, value).apply()

    var lastRules: GameRules
        get() {
            val raw = prefs.getString(KEY_LAST_RULES, null) ?: return GameRules()
            return runCatching { gson.fromJson(raw, GameRules::class.java) }.getOrDefault(GameRules())
        }
        set(value) = prefs.edit().putString(KEY_LAST_RULES, gson.toJson(value)).apply()

    companion object {
        private const val KEY_LANG = "lang"
        private const val KEY_THEME = "theme"
        private const val KEY_HIGH_CONTRAST = "high_contrast"
        private const val KEY_FOUR_COLOR = "four_color"
        private const val KEY_CARD_SIZE = "card_size"
        private const val KEY_SORT_MODE = "sort_mode"
        private const val KEY_PLAYABLE_FIRST = "playable_cards_first"
        private const val KEY_RU_SUIT_STYLE = "ru_suit_style"
        private const val KEY_ANIM_SPEED = "anim_speed"
        private const val KEY_BOT_SPEED = "bot_speed"
        private const val KEY_CONFIRM_MOVE = "confirm_move"
        private const val KEY_VERBOSITY = "verbosity"
        private const val KEY_SOUND_ENABLED = "sound_enabled"
        private const val KEY_SOUND_VOLUME = "sound_volume"
        private const val KEY_VOICE_MODE = "voice_over_mode"
        private const val KEY_VOICE_VOLUME = "voice_over_volume"
        private const val KEY_VIBRATION_ENABLED = "vibration_enabled"
        private const val KEY_LAST_RULES = "last_rules"
    }
}
