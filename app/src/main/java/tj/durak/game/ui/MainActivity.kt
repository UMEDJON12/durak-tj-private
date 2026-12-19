package tj.durak.game.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import tj.durak.game.R
import tj.durak.game.data.GameSaveManager
import tj.durak.game.data.PrefsManager
import tj.durak.game.data.TableTheme
import tj.durak.game.databinding.ActivityMainBinding

class MainActivity : BaseActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsManager
    private lateinit var saveManager: GameSaveManager
    private var lastLangCode: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        saveManager = GameSaveManager(this)
        lastLangCode = prefs.languageCode

        binding.btnContinue.setOnClickListener {
            val intent = Intent(this, GameActivity::class.java)
            intent.putExtra(GameActivity.EXTRA_RESUME_SAVED, true)
            startActivity(intent)
        }

        binding.btnPlayBots.setOnClickListener {
            val intent = Intent(this, GameSetupActivity::class.java)
            intent.putExtra(GameSetupActivity.EXTRA_IS_2V2, false)
            startActivity(intent)
        }

        binding.btnPlay2v2.setOnClickListener {
            val intent = Intent(this, GameSetupActivity::class.java)
            intent.putExtra(GameSetupActivity.EXTRA_IS_2V2, true)
            startActivity(intent)
        }

        binding.btnPlayBluetooth.setOnClickListener {
            startActivity(Intent(this, BluetoothLobbyActivity::class.java))
        }

        binding.btnStatistics.setOnClickListener {
            startActivity(Intent(this, StatsActivity::class.java))
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnRules.setOnClickListener {
            startActivity(Intent(this, RulesActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        if (prefs.languageCode != lastLangCode) {
            recreate()
            return
        }
        binding.btnContinue.visibility = if (saveManager.hasSavedGame()) View.VISIBLE else View.GONE
        applyThemeBackground()
    }

    private fun applyThemeBackground() {
        val bgRes = if (prefs.highContrastMode) {
            R.color.table_hc_bg
        } else {
            when (prefs.tableTheme) {
                TableTheme.GREEN -> R.color.table_green_bg
                TableTheme.BLUE -> R.color.table_blue_bg
                TableTheme.BURGUNDY -> R.color.table_burgundy_bg
                TableTheme.LIGHT -> R.color.table_light_bg
            }
        }
        binding.rootScroll.setBackgroundColor(ContextCompat.getColor(this, bgRes))
        val isLight = !prefs.highContrastMode && prefs.tableTheme == TableTheme.LIGHT
        val titleColor = if (isLight) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
        val subColor = if (isLight) 0xFF37474F.toInt() else 0xFFD0E8DC.toInt()
        binding.tvAppTitle.setTextColor(titleColor)
        binding.tvAppSubtitle.setTextColor(subColor)
        binding.btnRules.setTextColor(titleColor)
    }
}
