package tj.durak.game.engine

enum class Suit(val symbol: String, val sortOrder: Int) {
    SPADES("♠", 0),
    HEARTS("♥", 1),
    CLUBS("♣", 2),
    DIAMONDS("♦", 3);

    fun isRed(): Boolean = this == HEARTS || this == DIAMONDS
}

enum class Rank(val value: Int, val shortLabel: String) {
    TWO(2, "2"),
    THREE(3, "3"),
    FOUR(4, "4"),
    FIVE(5, "5"),
    SIX(6, "6"),
    SEVEN(7, "7"),
    EIGHT(8, "8"),
    NINE(9, "9"),
    TEN(10, "10"),
    JACK(11, "J"),
    QUEEN(12, "Q"),
    KING(13, "K"),
    ACE(14, "A");

    companion object {
        fun forDeckSize(deckSize: DeckSize): List<Rank> =
            entries.filter { it.value >= deckSize.minRankValue }
    }
}

data class Card(
    val suit: Suit,
    val rank: Rank
) {
    val id: String get() = "${rank.shortLabel}_${suit.name}"

    fun beats(other: Card, trumpSuit: Suit): Boolean {
        if (this.suit == other.suit) {
            return this.rank.value > other.rank.value
        }
        return this.suit == trumpSuit && other.suit != trumpSuit
    }
}

enum class DeckSize(val cardCount: Int, val minRankValue: Int) {
    DECK_24(24, 9),
    DECK_36(36, 6),
    DECK_52(52, 2);

    fun maxPlayers(): Int = minOf(6, cardCount / 6)

    fun pogonyRank(): Rank = if (this == DECK_24) Rank.NINE else Rank.SIX
}

enum class GameVariant {
    PODKIDNOY,
    PEREVODNOY
}

enum class ThrowInRule {
    NEIGHBORS_ONLY,
    ALL_PLAYERS
}

enum class GameMode {
    VS_BOTS,
    TEAM_2V2,
    BLUETOOTH
}

enum class BotDifficulty(val level: Int) {
    NOVICE(1),
    EASY(2),
    MEDIUM(3),
    HARD(4),
    MASTER(5)
}

enum class HandSortMode {
    BY_SUIT_TRUMP_RIGHT,
    BY_RANK,
    NONE
}

data class GameRules(
    val mode: GameMode = GameMode.VS_BOTS,
    val variant: GameVariant = GameVariant.PODKIDNOY,
    val withProezdnoy: Boolean = false,
    val deckSize: DeckSize = DeckSize.DECK_36,
    val playerCount: Int = 2,
    val throwInRule: ThrowInRule = ThrowInRule.NEIGHBORS_ONLY,
    val firstBitoFiveCards: Boolean = true,
    val allowThrowInAfterTake: Boolean = true,
    val allowPogony: Boolean = true,
    val botDifficulty: BotDifficulty = BotDifficulty.MEDIUM,
    val isTeam2v2Enabled: Boolean = false
) {
    val isTeam2v2: Boolean
        get() = mode == GameMode.TEAM_2V2 || (isTeam2v2Enabled && playerCount == 4)
}

data class RuleValidationResult(
    val isValid: Boolean,
    val maxAllowedPlayers: Int,
    val errorKey: String? = null
)

data class TableSlot(
    val attackCard: Card,
    val defenseCard: Card? = null,
    val attackerId: Int,
    val defenderId: Int? = null
) {
    val isDefended: Boolean get() = defenseCard != null
}

data class PlayerState(
    val id: Int,
    val name: String,
    val isHuman: Boolean,
    val isBot: Boolean,
    val teamId: Int? = null, // 0 or 1 in 2v2 mode, null otherwise
    val hand: List<Card> = emptyList(),
    val isOut: Boolean = false,
    val finishOrder: Int? = null,
    val bluetoothAddress: String? = null,
    val isDisconnected: Boolean = false
)

enum class TurnPhase {
    ATTACK,
    DEFENSE,
    THROW_IN_AFTER_TAKE,
    GAME_OVER
}

enum class GameEventType {
    GAME_STARTED,
    CARD_ATTACKED,
    CARD_THROWN_IN,
    CARD_DEFENDED,
    TRANSFERRED,
    PROEZDNOY_USED,
    DEFENDER_DECLARED_TAKE,
    DEFENDER_TOOK_CARDS,
    ROUND_BITO,
    PLAYER_PASSED,
    PLAYER_OUT,
    GAME_OVER_WIN,
    GAME_OVER_LOSE,
    GAME_OVER_DRAW,
    GAME_OVER_POGONY_WIN,
    GAME_OVER_POGONY_DOUBLE_WIN,
    GAME_OVER_POGONY_LOSE
}

data class GameEvent(
    val type: GameEventType,
    val playerId: Int? = null,
    val targetPlayerId: Int? = null,
    val card: Card? = null,
    val targetCard: Card? = null,
    val count: Int = 0
)

sealed class GameAction {
    abstract val playerId: Int

    data class Attack(override val playerId: Int, val card: Card) : GameAction()
    data class ThrowIn(override val playerId: Int, val card: Card) : GameAction()
    data class Defend(override val playerId: Int, val card: Card, val slotIndex: Int) : GameAction()
    data class Transfer(override val playerId: Int, val card: Card) : GameAction()
    data class Proezdnoy(override val playerId: Int, val trumpCard: Card) : GameAction()
    data class Take(override val playerId: Int) : GameAction()
    data class Pass(override val playerId: Int) : GameAction()
}

data class GameResult(
    val isDraw: Boolean,
    val loserId: Int?,
    val winningTeamId: Int?,
    val losingTeamId: Int?,
    val finishOrderIds: List<Int>,
    val pogonyCount: Int = 0
)

data class GameState(
    val rules: GameRules,
    val players: List<PlayerState>,
    val deck: List<Card>,
    val trumpCard: Card?,
    val trumpSuit: Suit,
    val discardPile: List<Card> = emptyList(),
    val table: List<TableSlot> = emptyList(),
    val attackerId: Int = 0,
    val defenderId: Int = 1,
    val activePlayerId: Int = 0,
    val phase: TurnPhase = TurnPhase.ATTACK,
    val passedThrowers: Set<Int> = emptySet(),
    val defenderTaking: Boolean = false,
    val firstBitoHappened: Boolean = false,
    val defenderInitialHandSize: Int = 6,
    val proezdnoyUsedThisRound: Boolean = false,
    val lastLoserId: Int? = null,
    val roundNumber: Int = 1,
    val nextFinishOrder: Int = 1,
    val gameResult: GameResult? = null,
    val lastEvents: List<GameEvent> = emptyList(),
    val isTeamMode: Boolean = false
) {
    fun getPlayer(id: Int): PlayerState = players.first { it.id == id }

    fun activePlayers(): List<PlayerState> = players.filter { !it.isOut }

    fun undefendedSlotIndices(): List<Int> =
        table.mapIndexedNotNull { idx, slot -> if (!slot.isDefended) idx else null }

    fun allDefended(): Boolean = table.isNotEmpty() && table.all { it.isDefended }

    fun tableRanks(): Set<Rank> = buildSet {
        for (slot in table) {
            add(slot.attackCard.rank)
            slot.defenseCard?.let { add(it.rank) }
        }
    }

    fun maxAttackCardsThisRound(): Int {
        val baseLimit = if (!firstBitoHappened && rules.firstBitoFiveCards) 5 else 6
        return minOf(baseLimit, defenderInitialHandSize)
    }
}
