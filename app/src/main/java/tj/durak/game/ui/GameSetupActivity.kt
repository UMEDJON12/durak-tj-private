package tj.durak.game.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import com.google.gson.Gson
import tj.durak.game.R
import tj.durak.game.data.PrefsManager
import tj.durak.game.databinding.ActivityGameSetupBinding
import tj.durak.game.engine.*

class GameSetupActivity : BaseActivity() {

    private lateinit var binding: ActivityGameSetupBinding
    private lateinit var prefs: PrefsManager
    private var is2v2: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGameSetupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        is2v2 = intent.getBooleanExtra(EXTRA_IS_2V2, false)

        binding.btnBack.setOnClickListener { finish() }
        binding.tvSetupTitle.setText(if (is2v2) R.string.setup_title_2v2 else R.string.setup_title)
        binding.sectionPlayers.visibility = if (is2v2) View.GONE else View.VISIBLE

        val saved = prefs.lastRules

        val playerOptions = (2..6).map { "$it" }
        binding.spinnerPlayers.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, playerOptions)
        binding.spinnerPlayers.setSelection((saved.playerCount - 2).coerceIn(0, 4))

        if (saved.variant == GameVariant.PEREVODNOY) {
            binding.rbPerevodnoy.isChecked = true
        } else {
            binding.rbPodkidnoy.isChecked = true
        }
        binding.switchProezdnoy.isChecked = saved.withProezdnoy
        binding.switchProezdnoy.visibility = if (binding.rbPerevodnoy.isChecked) View.VISIBLE else View.GONE

        binding.rgVariant.setOnCheckedChangeListener { _, checkedId ->
            binding.switchProezdnoy.visibility = if (checkedId == R.id.rbPerevodnoy) View.VISIBLE else View.GONE
        }

        val deckOptions = listOf(
            getString(R.string.deck_24),
            getString(R.string.deck_36),
            getString(R.string.deck_52)
        )
        binding.spinnerDeck.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, deckOptions)
        binding.spinnerDeck.setSelection(
            when (saved.deckSize) {
                DeckSize.DECK_24 -> 0
                DeckSize.DECK_36 -> 1
                DeckSize.DECK_52 -> 2
            }
        )

        val diffOptions = listOf(
            getString(R.string.diff_novice),
            getString(R.string.diff_easy),
            getString(R.string.diff_medium),
            getString(R.string.diff_hard),
            getString(R.string.diff_master)
        )
        binding.spinnerDifficulty.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, diffOptions)
        binding.spinnerDifficulty.setSelection((saved.botDifficulty.level - 1).coerceIn(0, 4))

        val throwOptions = listOf(
            getString(R.string.throw_neighbors),
            getString(R.string.throw_all)
        )
        binding.spinnerThrowIn.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, throwOptions)
        binding.spinnerThrowIn.setSelection(if (saved.throwInRule == ThrowInRule.ALL_PLAYERS) 1 else 0)

        binding.switchFirstBito5.isChecked = saved.firstBitoFiveCards
        binding.switchThrowAfterTake.isChecked = saved.allowThrowInAfterTake
        binding.switchAllowPogony.isChecked = saved.allowPogony

        val validator = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p0: AdapterView<*>?, p1: View?, p2: Int, p3: Long) {
                validateSelection()
            }
            override fun onNothingSelected(p0: AdapterView<*>?) = Unit
        }
        binding.spinnerPlayers.onItemSelectedListener = validator
        binding.spinnerDeck.onItemSelectedListener = validator

        binding.btnStartGame.setOnClickListener {
            val rules = buildRules()
            val validation = DurakEngine.validateRules(rules)
            if (!validation.isValid) {
                validateSelection()
                return@setOnClickListener
            }
            prefs.lastRules = rules
            val intent = Intent(this, GameActivity::class.java)
            intent.putExtra(GameActivity.EXTRA_RULES_JSON, Gson().toJson(rules))
            intent.putExtra(GameActivity.EXTRA_IS_TEAM_2V2, is2v2)
            startActivity(intent)
            finish()
        }

        validateSelection()
    }

    private fun buildRules(): GameRules {
        val playerCount = if (is2v2) 4 else (binding.spinnerPlayers.selectedItemPosition + 2)
        val deckSize = when (binding.spinnerDeck.selectedItemPosition) {
            0 -> DeckSize.DECK_24
            2 -> DeckSize.DECK_52
            else -> DeckSize.DECK_36
        }
        val variant = if (binding.rbPerevodnoy.isChecked) GameVariant.PEREVODNOY else GameVariant.PODKIDNOY
        val diff = BotDifficulty.entries[binding.spinnerDifficulty.selectedItemPosition.coerceIn(0, 4)]
        val throwIn = if (binding.spinnerThrowIn.selectedItemPosition == 1) {
            ThrowInRule.ALL_PLAYERS
        } else {
            ThrowInRule.NEIGHBORS_ONLY
        }
        return GameRules(
            mode = if (is2v2) GameMode.TEAM_2V2 else GameMode.VS_BOTS,
            variant = variant,
            withProezdnoy = variant == GameVariant.PEREVODNOY && binding.switchProezdnoy.isChecked,
            deckSize = deckSize,
            playerCount = playerCount,
            throwInRule = throwIn,
            firstBitoFiveCards = binding.switchFirstBito5.isChecked,
            allowThrowInAfterTake = binding.switchThrowAfterTake.isChecked,
            allowPogony = binding.switchAllowPogony.isChecked,
            botDifficulty = diff,
            isTeam2v2Enabled = is2v2
        )
    }

    private fun validateSelection() {
        val rules = buildRules()
        val result = DurakEngine.validateRules(rules)
        if (!result.isValid) {
            binding.tvWarningBanner.visibility = View.VISIBLE
            binding.tvWarningBanner.text = getString(
                R.string.setup_warning_too_many_players,
                rules.playerCount,
                rules.deckSize.cardCount,
                result.maxAllowedPlayers
            )
            binding.btnStartGame.isEnabled = false
        } else {
            binding.tvWarningBanner.visibility = View.GONE
            binding.btnStartGame.isEnabled = true
        }
    }

    companion object {
        const val EXTRA_IS_2V2 = "extra_is_2v2"
    }
}
