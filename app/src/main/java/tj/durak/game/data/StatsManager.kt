package tj.durak.game.data

import android.content.Context
import com.google.gson.Gson
import tj.durak.game.engine.BotDifficulty
import tj.durak.game.engine.GameMode

data class StatBucket(
    val played: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val draws: Int = 0,
    val currentStreak: Int = 0,
    val bestStreak: Int = 0,
    val pogonyGiven: Int = 0,
    val pogonyReceived: Int = 0
) {
    val winPercent: Int
        get() = if (played == 0) 0 else (wins * 100) / played

    fun record(outcome: MatchOutcome, pogonyCount: Int = 0): StatBucket {
        val safePogony = pogonyCount.coerceAtLeast(0)
        return when (outcome) {
            MatchOutcome.WIN -> {
                val streak = currentStreak + 1
                copy(
                    played = played + 1,
                    wins = wins + 1,
                    currentStreak = streak,
                    bestStreak = maxOf(bestStreak, streak),
                    pogonyGiven = pogonyGiven + safePogony
                )
            }
            MatchOutcome.LOSS -> copy(
                played = played + 1,
                losses = losses + 1,
                currentStreak = 0,
                pogonyReceived = pogonyReceived + safePogony
            )
            MatchOutcome.DRAW -> copy(
                played = played + 1,
                draws = draws + 1,
                currentStreak = 0
            )
        }
    }
}

enum class MatchOutcome { WIN, LOSS, DRAW }

data class AllStats(
    val overall: StatBucket = StatBucket(),
    val byMode: Map<String, StatBucket> = emptyMap(),
    val byDifficulty: Map<String, StatBucket> = emptyMap()
)

class StatsManager(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("durak_tj_stats", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun loadStats(): AllStats {
        val raw = prefs.getString(KEY_STATS, null) ?: return AllStats()
        return runCatching { gson.fromJson(raw, AllStats::class.java) }.getOrDefault(AllStats())
    }

    fun recordMatch(
        mode: GameMode,
        difficulty: BotDifficulty?,
        outcome: MatchOutcome,
        pogonyCount: Int = 0
    ) {
        val current = loadStats()
        val updatedOverall = current.overall.record(outcome, pogonyCount)

        val modeMap = current.byMode.toMutableMap()
        modeMap[mode.name] = (modeMap[mode.name] ?: StatBucket()).record(outcome, pogonyCount)

        val diffMap = current.byDifficulty.toMutableMap()
        if (difficulty != null && mode != GameMode.BLUETOOTH) {
            diffMap[difficulty.name] = (diffMap[difficulty.name] ?: StatBucket()).record(outcome, pogonyCount)
        }

        val updated = AllStats(updatedOverall, modeMap, diffMap)
        prefs.edit().putString(KEY_STATS, gson.toJson(updated)).apply()
    }

    fun resetAll() {
        prefs.edit().remove(KEY_STATS).apply()
    }

    companion object {
        private const val KEY_STATS = "all_stats_v1"
    }
}
