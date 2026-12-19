package tj.durak.game.data

import android.content.Context
import com.google.gson.Gson
import tj.durak.game.engine.GameState
import tj.durak.game.engine.TurnPhase

class GameSaveManager(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("durak_tj_save", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun saveGame(state: GameState) {
        if (state.phase == TurnPhase.GAME_OVER) {
            clearSave()
            return
        }
        prefs.edit().putString(KEY_SAVED_STATE, gson.toJson(state)).apply()
    }

    fun hasSavedGame(): Boolean = prefs.contains(KEY_SAVED_STATE)

    fun loadGame(): GameState? {
        val raw = prefs.getString(KEY_SAVED_STATE, null) ?: return null
        return runCatching { gson.fromJson(raw, GameState::class.java) }.getOrNull()
    }

    fun clearSave() {
        prefs.edit().remove(KEY_SAVED_STATE).apply()
    }

    companion object {
        private const val KEY_SAVED_STATE = "saved_game_state"
    }
}
