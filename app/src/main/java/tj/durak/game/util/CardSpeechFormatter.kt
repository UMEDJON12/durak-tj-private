package tj.durak.game.util

import android.content.Context
import tj.durak.game.R
import tj.durak.game.data.PrefsManager
import tj.durak.game.data.RussianSuitStyle
import tj.durak.game.engine.*

object CardSpeechFormatter {

    private fun isRussianFolkStyle(context: Context): Boolean {
        val prefs = PrefsManager(context)
        val lang = LocaleHelper.resolveLanguageCode(prefs.languageCode)
        return lang == "ru" && prefs.russianSuitStyle == RussianSuitStyle.FOLK
    }

    fun suitNominative(context: Context, suit: Suit): String {
        if (isRussianFolkStyle(context)) {
            return when (suit) {
                Suit.SPADES -> "Пики"
                Suit.HEARTS -> "Сердце"
                Suit.DIAMONDS -> "Кирпич"
                Suit.CLUBS -> "Крест"
            }
        }
        return when (suit) {
            Suit.SPADES -> context.getString(R.string.suit_spades_nom)
            Suit.HEARTS -> context.getString(R.string.suit_hearts_nom)
            Suit.DIAMONDS -> context.getString(R.string.suit_diamonds_nom)
            Suit.CLUBS -> context.getString(R.string.suit_clubs_nom)
        }
    }

    fun suitGenitive(context: Context, suit: Suit): String {
        if (isRussianFolkStyle(context)) {
            return when (suit) {
                Suit.SPADES -> "пик"
                Suit.HEARTS -> "сердце"
                Suit.DIAMONDS -> "кирпич"
                Suit.CLUBS -> "крест"
            }
        }
        return when (suit) {
            Suit.SPADES -> context.getString(R.string.suit_spades_gen)
            Suit.HEARTS -> context.getString(R.string.suit_hearts_gen)
            Suit.DIAMONDS -> context.getString(R.string.suit_diamonds_gen)
            Suit.CLUBS -> context.getString(R.string.suit_clubs_gen)
        }
    }

    fun rankName(context: Context, rank: Rank): String = when (rank) {
        Rank.TWO -> context.getString(R.string.rank_2)
        Rank.THREE -> context.getString(R.string.rank_3)
        Rank.FOUR -> context.getString(R.string.rank_4)
        Rank.FIVE -> context.getString(R.string.rank_5)
        Rank.SIX -> context.getString(R.string.rank_6)
        Rank.SEVEN -> context.getString(R.string.rank_7)
        Rank.EIGHT -> context.getString(R.string.rank_8)
        Rank.NINE -> context.getString(R.string.rank_9)
        Rank.TEN -> context.getString(R.string.rank_10)
        Rank.JACK -> context.getString(R.string.rank_j)
        Rank.QUEEN -> context.getString(R.string.rank_q)
        Rank.KING -> context.getString(R.string.rank_k)
        Rank.ACE -> context.getString(R.string.rank_a)
    }

    fun formatCard(context: Context, card: Card, trumpSuit: Suit? = null): String {
        val base = context.getString(
            R.string.card_name_format,
            rankName(context, card.rank),
            suitGenitive(context, card.suit)
        )
        return if (trumpSuit != null && card.suit == trumpSuit) {
            context.getString(R.string.card_trump_suffix, base)
        } else {
            base
        }
    }

    fun formatHandCardDescription(
        context: Context,
        card: Card,
        state: GameState,
        localPlayerId: Int
    ): String {
        val base = formatCard(context, card, state.trumpSuit)
        val actions = DurakEngine.getLegalTargetsForCard(state, localPlayerId, card)
        if (actions.isEmpty()) return base

        val hints = mutableListOf<String>()
        if (actions.any { it is GameAction.Defend }) hints.add(context.getString(R.string.hint_can_beat))
        if (actions.any { it is GameAction.Transfer || it is GameAction.Proezdnoy }) hints.add(context.getString(R.string.hint_can_transfer))
        if (actions.any { it is GameAction.ThrowIn }) hints.add(context.getString(R.string.hint_can_throw_in))
        if (actions.any { it is GameAction.Attack }) hints.add(context.getString(R.string.hint_can_attack))

        return if (hints.isEmpty()) base else "$base, ${hints.joinToString(", ")}"
    }

    fun buildTableAndTrumpSummary(context: Context, state: GameState, localPlayerId: Int): String {
        val sb = StringBuilder()
        sb.append(context.getString(R.string.announce_trump_is, suitNominative(context, state.trumpSuit)))
        if (state.trumpCard != null) {
            sb.append(" (").append(formatCard(context, state.trumpCard, null)).append(")")
        }
        sb.append(". ")

        if (state.table.isEmpty()) {
            sb.append(context.getString(R.string.announce_table_empty)).append(" ")
        } else {
            val undefended = state.table.filter { !it.isDefended }
            val defended = state.table.filter { it.isDefended }
            if (undefended.isNotEmpty()) {
                val list = undefended.joinToString(", ") { formatCard(context, it.attackCard, state.trumpSuit) }
                sb.append(context.getString(R.string.announce_undefended_cards, list)).append(". ")
            }
            if (defended.isNotEmpty()) {
                val list = defended.joinToString(", ") {
                    context.getString(
                        R.string.announce_defended_pair,
                        formatCard(context, it.attackCard, null),
                        formatCard(context, it.defenseCard!!, null)
                    )
                }
                sb.append(context.getString(R.string.announce_defended_cards, list)).append(". ")
            }
        }

        if (state.phase != TurnPhase.GAME_OVER) {
            val active = state.getPlayer(state.activePlayerId)
            val turnText = if (active.id == localPlayerId) {
                context.getString(R.string.announce_your_turn)
            } else {
                context.getString(R.string.announce_player_turn, active.name)
            }
            sb.append(turnText)
        }
        return sb.toString().trim()
    }

    fun buildDeckAndOpponentsSummary(context: Context, state: GameState, localPlayerId: Int): String {
        val sb = StringBuilder()
        sb.append(context.getString(R.string.announce_deck_count, state.deck.size)).append(". ")
        val localTeam = state.getPlayer(localPlayerId).teamId
        for (p in state.players) {
            if (p.id == localPlayerId) continue
            val teamSuffix = if (state.isTeamMode && localTeam != null) {
                if (p.teamId == localTeam) " (${context.getString(R.string.team_ally)})"
                else " (${context.getString(R.string.team_opponent)})"
            } else ""
            if (p.isOut) {
                sb.append(context.getString(R.string.announce_player_out_short, p.name + teamSuffix)).append(". ")
            } else {
                sb.append(context.getString(R.string.announce_player_cards, p.name + teamSuffix, p.hand.size)).append(". ")
            }
        }
        return sb.toString().trim()
    }

    fun formatEvent(context: Context, event: GameEvent, state: GameState, detailed: Boolean): String? {
        val actor = event.playerId?.let { state.getPlayer(it).name } ?: ""
        return when (event.type) {
            GameEventType.CARD_ATTACKED -> {
                val c = event.card?.let { formatCard(context, it, state.trumpSuit) } ?: return null
                context.getString(R.string.event_attacked, actor, c)
            }
            GameEventType.CARD_THROWN_IN -> {
                val c = event.card?.let { formatCard(context, it, state.trumpSuit) } ?: return null
                context.getString(R.string.event_thrown_in, actor, c)
            }
            GameEventType.CARD_DEFENDED -> {
                val c = event.card?.let { formatCard(context, it, state.trumpSuit) } ?: return null
                if (detailed && event.targetCard != null) {
                    val t = formatCard(context, event.targetCard, null)
                    context.getString(R.string.event_defended_detailed, actor, c, t)
                } else {
                    context.getString(R.string.event_defended, actor, c)
                }
            }
            GameEventType.TRANSFERRED -> {
                val c = event.card?.let { formatCard(context, it, state.trumpSuit) } ?: return null
                val target = event.targetPlayerId?.let { state.getPlayer(it).name } ?: ""
                context.getString(R.string.event_transferred, actor, c, target)
            }
            GameEventType.PROEZDNOY_USED -> {
                val c = event.card?.let { formatCard(context, it, state.trumpSuit) } ?: return null
                val target = event.targetPlayerId?.let { state.getPlayer(it).name } ?: ""
                context.getString(R.string.event_proezdnoy, actor, c, target)
            }
            GameEventType.DEFENDER_DECLARED_TAKE -> context.getString(R.string.event_declared_take, actor)
            GameEventType.DEFENDER_TOOK_CARDS -> context.getString(R.string.event_took_cards, actor, event.count)
            GameEventType.ROUND_BITO -> context.getString(R.string.event_bito)
            GameEventType.PLAYER_PASSED -> if (detailed) context.getString(R.string.event_passed, actor) else null
            GameEventType.PLAYER_OUT -> context.getString(R.string.event_player_out, actor)
            GameEventType.GAME_OVER_DRAW -> context.getString(R.string.result_draw_title)
            GameEventType.GAME_OVER_WIN -> context.getString(R.string.result_win_title)
            GameEventType.GAME_OVER_LOSE -> context.getString(R.string.result_lose_title)
            GameEventType.GAME_OVER_POGONY_WIN -> context.getString(R.string.result_pogony_win_title)
            GameEventType.GAME_OVER_POGONY_DOUBLE_WIN -> context.getString(R.string.result_pogony_double_win_title)
            GameEventType.GAME_OVER_POGONY_LOSE -> context.getString(R.string.result_pogony_lose_title)
            GameEventType.GAME_STARTED -> null
        }
    }
}
