package tj.durak.game.bluetooth

import com.google.gson.Gson
import tj.durak.game.engine.*

/**
 * Wire protocol for Bluetooth RFCOMM multiplayer.
 * Host runs the authoritative DurakEngine and sends each client a personalized snapshot
 * containing ONLY that client's cards (hidden information privacy).
 */
object BluetoothProtocol {
    const val SERVICE_NAME = "DurakTJ_Multiplayer"
    const val SERVICE_UUID = "8f4b7e20-6c3a-4d91-9e12-447572616b54"

    private val gson = Gson()

    data class WireEnvelope(
        val type: String,
        val payloadJson: String
    )

    data class HelloPayload(
        val playerName: String
    )

    data class LobbyStatePayload(
        val rules: GameRules,
        val isTeamMode: Boolean,
        val playerNames: List<String>,
        val assignedPlayerId: Int,
        val totalSeats: Int
    )

    /**
     * Personalized game snapshot sent to a specific player.
     * Other players have empty hands in this payload and only expose [cardCount].
     */
    data class PublicPlayerInfo(
        val id: Int,
        val name: String,
        val isHuman: Boolean,
        val isBot: Boolean,
        val teamId: Int?,
        val cardCount: Int,
        val isOut: Boolean,
        val finishOrder: Int?,
        val isDisconnected: Boolean
    )

    data class ClientGameSnapshot(
        val receiverPlayerId: Int,
        val receiverHand: List<Card>,
        val rules: GameRules,
        val isTeamMode: Boolean,
        val players: List<PublicPlayerInfo>,
        val deckCount: Int,
        val trumpCard: Card?,
        val trumpSuit: Suit,
        val discardCount: Int,
        val table: List<TableSlot>,
        val attackerId: Int,
        val defenderId: Int,
        val activePlayerId: Int,
        val phase: TurnPhase,
        val passedThrowers: List<Int>,
        val defenderTaking: Boolean,
        val firstBitoHappened: Boolean,
        val defenderInitialHandSize: Int,
        val proezdnoyUsedThisRound: Boolean,
        val roundNumber: Int,
        val gameResult: GameResult?,
        val lastEvents: List<GameEvent>
    )

    data class ClientActionPayload(
        val actionType: String, // ATTACK, THROW_IN, DEFEND, TRANSFER, PROEZDNOY, TAKE, PASS
        val playerId: Int,
        val card: Card? = null,
        val slotIndex: Int = -1
    )

    data class DisconnectNoticePayload(
        val playerId: Int,
        val playerName: String,
        val replacedByBot: Boolean
    )

    fun toPersonalizedSnapshot(state: GameState, targetPlayerId: Int): ClientGameSnapshot {
        val targetPlayer = state.getPlayer(targetPlayerId)
        val publicPlayers = state.players.map { p ->
            PublicPlayerInfo(
                id = p.id,
                name = p.name,
                isHuman = p.isHuman,
                isBot = p.isBot,
                teamId = p.teamId,
                cardCount = p.hand.size,
                isOut = p.isOut,
                finishOrder = p.finishOrder,
                isDisconnected = p.isDisconnected
            )
        }
        return ClientGameSnapshot(
            receiverPlayerId = targetPlayerId,
            receiverHand = targetPlayer.hand,
            rules = state.rules,
            isTeamMode = state.isTeamMode,
            players = publicPlayers,
            deckCount = state.deck.size,
            trumpCard = state.trumpCard,
            trumpSuit = state.trumpSuit,
            discardCount = state.discardPile.size,
            table = state.table,
            attackerId = state.attackerId,
            defenderId = state.defenderId,
            activePlayerId = state.activePlayerId,
            phase = state.phase,
            passedThrowers = state.passedThrowers.toList(),
            defenderTaking = state.defenderTaking,
            firstBitoHappened = state.firstBitoHappened,
            defenderInitialHandSize = state.defenderInitialHandSize,
            proezdnoyUsedThisRound = state.proezdnoyUsedThisRound,
            roundNumber = state.roundNumber,
            gameResult = state.gameResult,
            lastEvents = state.lastEvents
        )
    }

    /**
     * Reconstructs a client-side GameState from a snapshot (with placeholder cards for hidden hands
     * purely for count display; the client UI only ever reads localPlayer's real hand).
     */
    fun snapshotToLocalGameState(snap: ClientGameSnapshot): GameState {
        val dummyCard = Card(Suit.SPADES, Rank.SIX)
        val players = snap.players.map { info ->
            val hand = if (info.id == snap.receiverPlayerId) {
                snap.receiverHand
            } else {
                List(info.cardCount) { dummyCard }
            }
            PlayerState(
                id = info.id,
                name = info.name,
                isHuman = info.isHuman,
                isBot = info.isBot,
                teamId = info.teamId,
                hand = hand,
                isOut = info.isOut,
                finishOrder = info.finishOrder,
                isDisconnected = info.isDisconnected
            )
        }
        val dummyDeck = List(snap.deckCount) { idx ->
            if (idx == snap.deckCount - 1 && snap.trumpCard != null) snap.trumpCard else dummyCard
        }
        val dummyDiscard = List(snap.discardCount) { dummyCard }

        return GameState(
            rules = snap.rules,
            players = players,
            deck = dummyDeck,
            trumpCard = snap.trumpCard,
            trumpSuit = snap.trumpSuit,
            discardPile = dummyDiscard,
            table = snap.table,
            attackerId = snap.attackerId,
            defenderId = snap.defenderId,
            activePlayerId = snap.activePlayerId,
            phase = snap.phase,
            passedThrowers = snap.passedThrowers.toSet(),
            defenderTaking = snap.defenderTaking,
            firstBitoHappened = snap.firstBitoHappened,
            defenderInitialHandSize = snap.defenderInitialHandSize,
            proezdnoyUsedThisRound = snap.proezdnoyUsedThisRound,
            roundNumber = snap.roundNumber,
            gameResult = snap.gameResult,
            lastEvents = snap.lastEvents,
            isTeamMode = snap.isTeamMode
        )
    }

    fun actionToPayload(action: GameAction): ClientActionPayload = when (action) {
        is GameAction.Attack -> ClientActionPayload("ATTACK", action.playerId, action.card)
        is GameAction.ThrowIn -> ClientActionPayload("THROW_IN", action.playerId, action.card)
        is GameAction.Defend -> ClientActionPayload("DEFEND", action.playerId, action.card, action.slotIndex)
        is GameAction.Transfer -> ClientActionPayload("TRANSFER", action.playerId, action.card)
        is GameAction.Proezdnoy -> ClientActionPayload("PROEZDNOY", action.playerId, action.trumpCard)
        is GameAction.Take -> ClientActionPayload("TAKE", action.playerId)
        is GameAction.Pass -> ClientActionPayload("PASS", action.playerId)
    }

    fun payloadToAction(p: ClientActionPayload): GameAction? = when (p.actionType) {
        "ATTACK" -> p.card?.let { GameAction.Attack(p.playerId, it) }
        "THROW_IN" -> p.card?.let { GameAction.ThrowIn(p.playerId, it) }
        "DEFEND" -> p.card?.let { GameAction.Defend(p.playerId, it, p.slotIndex) }
        "TRANSFER" -> p.card?.let { GameAction.Transfer(p.playerId, it) }
        "PROEZDNOY" -> p.card?.let { GameAction.Proezdnoy(p.playerId, it) }
        "TAKE" -> GameAction.Take(p.playerId)
        "PASS" -> GameAction.Pass(p.playerId)
        else -> null
    }

    fun encode(type: String, payload: Any): String {
        val env = WireEnvelope(type, gson.toJson(payload))
        return gson.toJson(env)
    }

    fun decode(line: String): WireEnvelope? = runCatching {
        gson.fromJson(line, WireEnvelope::class.java)
    }.getOrNull()

    fun <T> decodePayload(env: WireEnvelope, clazz: Class<T>): T? = runCatching {
        gson.fromJson(env.payloadJson, clazz)
    }.getOrNull()
}
