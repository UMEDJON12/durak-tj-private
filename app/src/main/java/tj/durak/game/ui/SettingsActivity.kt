package tj.durak.game.ui

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.SeekBar
import tj.durak.game.R
import tj.durak.game.data.*
import tj.durak.game.databinding.ActivitySettingsBinding
import tj.durak.game.engine.HandSortMode
import tj.durak.game.util.LocaleHelper

class SettingsActivity : BaseActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PrefsManager
    private var initializing = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        binding.btnBack.setOnClickListener { finish() }

        setupSpinners()
        setupSwitchesAndVolume()
        initializing = false
    }

    private fun setupSpinners() {
        val langCodes = listOf("auto", "ru", "tg", "en")
        val langNames = listOf(
            getString(R.string.lang_auto),
            getString(R.string.lang_ru),
            getString(R.string.lang_tg),
            getString(R.string.lang_en)
        )
        binding.spinnerLanguage.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, langNames)
        binding.spinnerLanguage.setSelection(langCodes.indexOf(prefs.languageCode).coerceAtLeast(0))
        binding.spinnerLanguage.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p0: AdapterView<*>?, p1: View?, pos: Int, p3: Long) {
                if (initializing) return
                val chosen = langCodes[pos]
                if (chosen != prefs.languageCode) {
                    LocaleHelper.applyLanguage(this@SettingsActivity, chosen)
                    recreate()
                }
            }
            override fun onNothingSelected(p0: AdapterView<*>?) = Unit
        }

        val themes = TableTheme.entries
        val themeNames = listOf(
            getString(R.string.theme_green),
            getString(R.string.theme_blue),
            getString(R.string.theme_burgundy),
            getString(R.string.theme_light)
        )
        binding.spinnerTheme.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, themeNames)
        binding.spinnerTheme.setSelection(themes.indexOf(prefs.tableTheme))
        binding.spinnerTheme.onItemSelectedListener = simpleSelect { pos ->
            prefs.tableTheme = themes[pos]
        }

        val sizes = CardSizeOption.entries
        val sizeNames = listOf(
            getString(R.string.size_normal),
            getString(R.string.size_large),
            getString(R.string.size_xlarge)
        )
        binding.spinnerCardSize.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, sizeNames)
        binding.spinnerCardSize.setSelection(sizes.indexOf(prefs.cardSize))
        binding.spinnerCardSize.onItemSelectedListener = simpleSelect { pos ->
            prefs.cardSize = sizes[pos]
        }

        val sorts = HandSortMode.entries
        val sortNames = listOf(
            getString(R.string.sort_suit),
            getString(R.string.sort_rank),
            getString(R.string.sort_none)
        )
        binding.spinnerSortMode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, sortNames)
        binding.spinnerSortMode.setSelection(sorts.indexOf(prefs.handSortMode))
        binding.spinnerSortMode.onItemSelectedListener = simpleSelect { pos ->
            prefs.handSortMode = sorts[pos]
        }

        val anims = AnimationSpeed.entries
        val animNames = listOf(
            getString(R.string.anim_smooth),
            getString(R.string.anim_fast),
            getString(R.string.anim_off)
        )
        binding.spinnerAnimation.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, animNames)
        binding.spinnerAnimation.setSelection(anims.indexOf(prefs.animationSpeed))
        binding.spinnerAnimation.onItemSelectedListener = simpleSelect { pos ->
            prefs.animationSpeed = anims[pos]
        }

        val verbosities = SpeechVerbosity.entries
        val verbNames = listOf(
            getString(R.string.verbosity_concise),
            getString(R.string.verbosity_detailed)
        )
        binding.spinnerVerbosity.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, verbNames)
        binding.spinnerVerbosity.setSelection(verbosities.indexOf(prefs.speechVerbosity))
        binding.spinnerVerbosity.onItemSelectedListener = simpleSelect { pos ->
            prefs.speechVerbosity = verbosities[pos]
        }

        val speeds = BotSpeed.entries
        val speedNames = listOf(
            getString(R.string.speed_slow),
            getString(R.string.speed_medium),
            getString(R.string.speed_fast)
        )
        binding.spinnerBotSpeed.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, speedNames)
        binding.spinnerBotSpeed.setSelection(speeds.indexOf(prefs.botSpeed))
        binding.spinnerBotSpeed.onItemSelectedListener = simpleSelect { pos ->
            prefs.botSpeed = speeds[pos]
        }

        // Russian suit naming style (CLASSIC / FOLK)
        val suitStyles = RussianSuitStyle.entries
        val suitStyleNames = listOf(
            getString(R.string.suit_style_classic),
            getString(R.string.suit_style_folk)
        )
        binding.spinnerRuSuitStyle.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, suitStyleNames)
        binding.spinnerRuSuitStyle.setSelection(suitStyles.indexOf(prefs.russianSuitStyle))
        binding.spinnerRuSuitStyle.onItemSelectedListener = simpleSelect { pos ->
            prefs.russianSuitStyle = suitStyles[pos]
        }

        // Voice-Over mode (OFF / EVENTS_ONLY / FULL)
        val voiceModes = VoiceOverMode.entries
        val voiceNames = listOf(
            getString(R.string.voice_mode_off),
            getString(R.string.voice_mode_events),
            getString(R.string.voice_mode_full)
        )
        binding.spinnerVoiceMode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, voiceNames)
        val currentEffective = prefs.getEffectiveVoiceOverMode(isScreenReaderActive())
        binding.spinnerVoiceMode.setSelection(voiceModes.indexOf(currentEffective))
        binding.spinnerVoiceMode.onItemSelectedListener = simpleSelect { pos ->
            prefs.voiceOverModeExplicit = voiceModes[pos]
        }
    }

    private fun setupSwitchesAndVolume() {
        binding.switchHighContrast.isChecked = prefs.highContrastMode
        binding.switchFourColor.isChecked = prefs.fourColorDeck
        binding.switchPlayableFirst.isChecked = prefs.playableCardsFirst
        binding.switchPlayableFirst.setOnCheckedChangeListener { _, checked ->
            prefs.playableCardsFirst = checked
        }
        binding.switchConfirmMove.isChecked = prefs.confirmMove
        binding.switchSound.isChecked = prefs.soundEnabled
        binding.switchVibration.isChecked = prefs.vibrationEnabled

        binding.switchHighContrast.setOnCheckedChangeListener { _, checked ->
            prefs.highContrastMode = checked
            if (checked) {
                binding.switchFourColor.isChecked = true
            }
        }
        binding.switchFourColor.setOnCheckedChangeListener { _, checked ->
            prefs.fourColorDeck = checked
        }
        binding.switchConfirmMove.setOnCheckedChangeListener { _, checked ->
            prefs.confirmMove = checked
        }
        binding.switchSound.setOnCheckedChangeListener { _, checked ->
            prefs.soundEnabled = checked
        }
        binding.switchVibration.setOnCheckedChangeListener { _, checked ->
            prefs.vibrationEnabled = checked
        }

        binding.seekVoiceVolume.progress = prefs.voiceVolume
        val voiceVolText = getString(R.string.settings_voice_volume, prefs.voiceVolume)
        binding.tvVoiceVolumeLabel.text = voiceVolText
        binding.seekVoiceVolume.contentDescription = voiceVolText
        binding.seekVoiceVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    prefs.voiceVolume = progress
                    val label = getString(R.string.settings_voice_volume, progress)
                    binding.tvVoiceVolumeLabel.text = label
                    binding.seekVoiceVolume.contentDescription = label
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        binding.seekVolume.progress = prefs.soundVolume
        val soundVolText = getString(R.string.settings_sound_volume, prefs.soundVolume)
        binding.tvVolumeLabel.text = soundVolText
        binding.seekVolume.contentDescription = soundVolText
        binding.seekVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    prefs.soundVolume = progress
                    val label = getString(R.string.settings_sound_volume, progress)
                    binding.tvVolumeLabel.text = label
                    binding.seekVolume.contentDescription = label
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })
    }

    private fun simpleSelect(onPick: (Int) -> Unit) = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(p0: AdapterView<*>?, p1: View?, pos: Int, p3: Long) {
            if (!initializing) onPick(pos)
        }
        override fun onNothingSelected(p0: AdapterView<*>?) = Unit
    }
}
