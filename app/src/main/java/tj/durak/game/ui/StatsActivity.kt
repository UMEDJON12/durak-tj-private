package tj.durak.game.ui

import android.graphics.Color
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import tj.durak.game.R
import tj.durak.game.data.StatBucket
import tj.durak.game.data.StatsManager
import tj.durak.game.databinding.ActivityStatsBinding
import tj.durak.game.engine.BotDifficulty
import tj.durak.game.engine.GameMode

class StatsActivity : BaseActivity() {

    private lateinit var binding: ActivityStatsBinding
    private lateinit var statsManager: StatsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityStatsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        statsManager = StatsManager(this)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnResetStats.setOnClickListener { confirmReset() }

        renderStats()
    }

    private fun renderStats() {
        binding.statsContainer.removeAllViews()
        val all = statsManager.loadStats()

        addSectionHeader(getString(R.string.stats_overall))
        addBucketCard(getString(R.string.stats_overall), all.overall)

        addSectionHeader(getString(R.string.stats_by_mode))
        val modeLabels = listOf(
            GameMode.VS_BOTS to getString(R.string.menu_play_bots),
            GameMode.TEAM_2V2 to getString(R.string.menu_play_2v2),
            GameMode.BLUETOOTH to getString(R.string.menu_play_bluetooth)
        )
        for ((mode, label) in modeLabels) {
            addBucketCard(label, all.byMode[mode.name] ?: StatBucket())
        }

        addSectionHeader(getString(R.string.stats_by_difficulty))
        val diffLabels = listOf(
            BotDifficulty.NOVICE to getString(R.string.diff_novice),
            BotDifficulty.EASY to getString(R.string.diff_easy),
            BotDifficulty.MEDIUM to getString(R.string.diff_medium),
            BotDifficulty.HARD to getString(R.string.diff_hard),
            BotDifficulty.MASTER to getString(R.string.diff_master)
        )
        for ((diff, label) in diffLabels) {
            addBucketCard(label, all.byDifficulty[diff.name] ?: StatBucket())
        }
    }

    private fun addSectionHeader(title: String) {
        val tv = TextView(this).apply {
            text = title
            textSize = 18f
            setTextColor(ContextCompat.getColor(context, R.color.brand_accent))
            setPadding(0, 20, 0, 8)
            isAccessibilityHeading = true
        }
        binding.statsContainer.addView(tv)
    }

    private fun addBucketCard(title: String, b: StatBucket) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.surface_card))
            setPadding(24, 18, 24, 18)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
            isFocusable = true
        }

        val summary = "${getString(R.string.stats_played)}: ${b.played}  •  " +
            "${getString(R.string.stats_wins)}: ${b.wins}  •  " +
            "${getString(R.string.stats_losses)}: ${b.losses}  •  " +
            "${getString(R.string.stats_draws)}: ${b.draws}\n" +
            "${getString(R.string.stats_win_rate)}: ${b.winPercent}%  •  " +
            "${getString(R.string.stats_best_streak)}: ${b.bestStreak}\n" +
            "${getString(R.string.stats_pogony_given)}: ${b.pogonyGiven}  •  " +
            "${getString(R.string.stats_pogony_received)}: ${b.pogonyReceived}"

        val tvTitle = TextView(this).apply {
            text = title
            textSize = 16f
            setTextColor(Color.WHITE)
        }
        val tvBody = TextView(this).apply {
            text = summary
            textSize = 14f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary_dark))
            setPadding(0, 6, 0, 0)
        }
        card.addView(tvTitle)
        card.addView(tvBody)
        binding.statsContainer.addView(card)
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle(R.string.stats_reset_confirm_title)
            .setMessage(R.string.stats_reset_confirm_msg)
            .setPositiveButton(R.string.stats_reset) { _, _ ->
                statsManager.resetAll()
                renderStats()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }
}
