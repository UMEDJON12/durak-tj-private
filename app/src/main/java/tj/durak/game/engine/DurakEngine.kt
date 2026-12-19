package tj.durak.game.engine

import kotlin.random.Random

object DurakEngine {

    fun validateRules(rules: GameRules): RuleValidationResult {
        val effectivePlayers = if (rules.isTeam2v2) 4 else rules.playerCount
        val maxPlayers = rules.deckSize.maxPlayers()
        if (effectivePlayers < 2 || effectivePlayers > 6) {
            return RuleValidationResult(false, maxPlayers, "invalid_player_count")
        }
        if (effectivePlayers * 6 > rules.deckSize.cardCount) {
            return RuleValidationResult(false, maxPlayers, "too_many_players_for_deck")
        }
        return RuleValidationResult(true, maxPlayers, null)
    }

    fun createDeck(deckSize: DeckSize, random: Random = Random.Default): List<Card> {
        val ranks = Rank.forDeckSize(deckSize)
        val cards = mutableListOf<Card>()
        for (suit in Suit.entries) {
            for (rank in ranks) {
                cards.add(Card(suit, rank))
            }
        }
        cards.shuffle(random)
        return cards
    }

    fun startNewGame(
        rules: GameRules,
        playerNames: List<String>,
        humanIndices: Set<Int> = setOf(0),
        bluetoothAddresses: Map<Int, String> = emptyMap(),
        isTeamMode: Boolean = rules.isTeam2v2,
        previousLoserId: Int? = null,
        random: Random = Random.Default
    ): GameState {
        val count = if (isTeamMode) 4 else rules.playerCount.coerceIn(2, rules.deckSize.maxPlayers())
        val deck = createDeck(rules.deckSize, random).toMutableList()

        val players = (0 until count).map { idx ->
            val hand = mutableListOf<Card>()
            repeat(6) {
                if (deck.isNotEmpty()) hand.add(deck.removeAt(0))
            }
            val teamId = if (isTeamMode) idx % 2 else null
            val isHuman = idx in humanIndices
            PlayerState(
                id = idx,
                name = playerNames.getOrElse(idx) { "Player ${idx + 1}" },
                isHuman = isHuman,
                isBot = !isHuman,
                teamId = teamId,
                hand = hand,
                isOut = false,
                bluetoothAddress = bluetoothAddresses[idx]
            )
        }

        val trumpCard: Card?
        val trumpSuit: Suit
        if (deck.isNotEmpty()) {
            trumpCard = deck.last()
            trumpSuit = trumpCard.suit
        } else {
            val lastDealt = players.last().hand.last()
            trumpCard = null
            trumpSuit = lastDealt.suit
        }

        val (firstAttacker, firstDefender) = determineFirstAttackerAndDefender(
            players = players,
            trumpSuit = trumpSuit,
            isTeamMode = isTeamMode,
            previousLoserId = previousLoserId
        )

        val defenderHandSize = players[firstDefender].hand.size

        return GameState(
            rules = rules.copy(playerCount = count, isTeam2v2Enabled = isTeamMode),
            players = players,
            deck = deck,
            trumpCard = trumpCard,
            trumpSuit = trumpSuit,
            discardPile = emptyList(),
            table = emptyList(),
            attackerId = firstAttacker,
            defenderId = firstDefender,
            activePlayerId = firstAttacker,
            phase = TurnPhase.ATTACK,
            passedThrowers = emptySet(),
            defenderTaking = false,
            firstBitoHappened = false,
            defenderInitialHandSize = defenderHandSize,
            proezdnoyUsedThisRound = false,
            lastLoserId = previousLoserId,
            roundNumber = 1,
            nextFinishOrder = 1,
            gameResult = null,
            lastEvents = listOf(GameEvent(GameEventType.GAME_STARTED, playerId = firstAttacker)),
            isTeamMode = isTeamMode
        )
    }

    private fun determineFirstAttackerAndDefender(
        players: List<PlayerState>,
        trumpSuit: Suit,
        isTeamMode: Boolean,
        previousLoserId: Int?
    ): Pair<Int, Int> {
        val count = players.size
        val attackerId: Int = if (previousLoserId != null && previousLoserId in 0 until count) {
            findPreviousOpponent(players, previousLoserId, isTeamMode)
        } else {
            var lowestTrumpRank = Int.MAX_VALUE
            var holderId = 0
            for (p in players) {
                val minTrump = p.hand.filter { it.suit == trumpSuit }.minByOrNull { it.rank.value }
                if (minTrump != null && minTrump.rank.value < lowestTrumpRank) {
                    lowestTrumpRank = minTrump.rank.value
                    holderId = p.id
                }
            }
            holderId
        }
        val defenderId = findNextDefender(players, attackerId, isTeamMode) ?: ((attackerId + 1) % count)
        return attackerId to defenderId
    }

    private fun findPreviousOpponent(
        players: List<PlayerState>,
        targetId: Int,
        isTeamMode: Boolean
    ): Int {
        val n = players.size
        val targetTeam = players[targetId].teamId
        for (offset in 1 until n) {
            val candidate = (targetId - offset + n) % n
            if (!players[candidate].isOut) {
                if (!isTeamMode || players[candidate].teamId != targetTeam) {
                    return candidate
                }
            }
        }
        return (targetId - 1 + n) % n
    }

    fun findNextActivePlayer(players: List<PlayerState>, afterId: Int): Int? {
        val n = players.size
        for (offset in 1 until n) {
            val candidate = (afterId + offset) % n
            if (!players[candidate].isOut) return candidate
        }
        return null
    }

    fun findNextDefender(players: List<PlayerState>, attackerId: Int, isTeamMode: Boolean): Int? {
        val n = players.size
        val attackerTeam = players[attackerId].teamId
        for (offset in 1 until n) {
            val candidate = (attackerId + offset) % n
            val p = players[candidate]
            if (!p.isOut && (!isTeamMode || p.teamId != attackerTeam)) {
                return candidate
            }
        }
        return null
    }

    fun getEligibleThrowers(state: GameState): List<Int> {
        val n = state.players.size
        val defender = state.getPlayer(state.defenderId)
        val result = mutableListOf<Int>()

        fun isValidThrower(id: Int): Boolean {
            if (id == state.defenderId) return false
            val p = state.getPlayer(id)
            if (p.isOut || p.hand.isEmpty()) return false
            if (state.isTeamMode && p.teamId == defender.teamId) return false
            return true
        }

        if (isValidThrower(state.attackerId)) {
            result.add(state.attackerId)
        }

        if (state.rules.throwInRule == ThrowInRule.NEIGHBORS_ONLY) {
            val rightNeighbor = findNextActivePlayer(state.players, state.defenderId)
            if (rightNeighbor != null && rightNeighbor != state.attackerId && isValidThrower(rightNeighbor)) {
                result.add(rightNeighbor)
            }
        } else {
            for (offset in 1 until n) {
                val id = (state.attackerId + offset) % n
                if (id != state.attackerId && isValidThrower(id) && id !in result) {
                    result.add(id)
                }
            }
        }
        return result
    }

    fun canTransferWithCard(state: GameState, playerId: Int, card: Card): Boolean {
        if (state.phase != TurnPhase.DEFENSE) return false
        if (playerId != state.defenderId) return false
        if (state.rules.variant != GameVariant.PEREVODNOY) return false
        if (state.table.isEmpty() || state.table.any { it.isDefended }) return false
        if (state.table.first().attackCard.rank != card.rank) return false

        val nextDefenderId = findNextDefender(state.players, state.defenderId, state.isTeamMode) ?: return false
        val nextDefender = state.getPlayer(nextDefenderId)
        val newAttackCount = state.table.size + 1
        val roundLimit = if (!state.firstBitoHappened && state.rules.firstBitoFiveCards) 5 else 6
        if (newAttackCount > roundLimit) return false
        return nextDefender.hand.size >= newAttackCount
    }

    fun canUseProezdnoy(state: GameState, playerId: Int, trumpCard: Card): Boolean {
        if (state.phase != TurnPhase.DEFENSE) return false
        if (playerId != state.defenderId) return false
        if (state.rules.variant != GameVariant.PEREVODNOY) return false
        if (!state.rules.withProezdnoy || state.proezdnoyUsedThisRound) return false
        if (state.table.isEmpty() || state.table.any { it.isDefended }) return false
        if (trumpCard.suit != state.trumpSuit) return false
        if (trumpCard.rank != state.table.first().attackCard.rank) return false

        val nextDefenderId = findNextDefender(state.players, state.defenderId, state.isTeamMode) ?: return false
        val nextDefender = state.getPlayer(nextDefenderId)
        return nextDefender.hand.size >= state.table.size
    }

    fun canThrowInCard(state: GameState, playerId: Int, card: Card): Boolean {
        if (state.phase != TurnPhase.ATTACK && state.phase != TurnPhase.THROW_IN_AFTER_TAKE) return false
        if (state.table.isEmpty()) return false
        if (playerId !in getEligibleThrowers(state)) return false
        if (playerId in state.passedThrowers) return false
        if (state.table.size >= state.maxAttackCardsThisRound()) return false
        val defender = state.getPlayer(state.defenderId)
        val undefendedCount = state.undefendedSlotIndices().size
        if (!state.defenderTaking && undefendedCount >= defender.hand.size) return false
        return card.rank in state.tableRanks()
    }

    fun getLegalActions(state: GameState, playerId: Int): List<GameAction> {
        if (state.phase == TurnPhase.GAME_OVER) return emptyList()
        if (playerId != state.activePlayerId) return emptyList()

        val player = state.getPlayer(playerId)
        if (player.isOut) return emptyList()

        val actions = mutableListOf<GameAction>()

        when (state.phase) {
            TurnPhase.ATTACK -> {
                if (state.table.isEmpty()) {
                    for (card in player.hand) {
                        actions.add(GameAction.Attack(playerId, card))
                    }
                } else {
                    for (card in player.hand) {
                        if (canThrowInCard(state, playerId, card)) {
                            actions.add(GameAction.ThrowIn(playerId, card))
                        }
                    }
                    actions.add(GameAction.Pass(playerId))
                }
            }

            TurnPhase.DEFENSE -> {
                val undefended = state.undefendedSlotIndices()
                for (card in player.hand) {
                    for (slotIdx in undefended) {
                        if (card.beats(state.table[slotIdx].attackCard, state.trumpSuit)) {
                            actions.add(GameAction.Defend(playerId, card, slotIdx))
                        }
                    }
                    if (canTransferWithCard(state, playerId, card)) {
                        actions.add(GameAction.Transfer(playerId, card))
                    }
                    if (canUseProezdnoy(state, playerId, card)) {
                        actions.add(GameAction.Proezdnoy(playerId, card))
                    }
                }
                actions.add(GameAction.Take(playerId))
            }

            TurnPhase.THROW_IN_AFTER_TAKE -> {
                for (card in player.hand) {
                    if (canThrowInCard(state, playerId, card)) {
                        actions.add(GameAction.ThrowIn(playerId, card))
                    }
                }
                actions.add(GameAction.Pass(playerId))
            }

            TurnPhase.GAME_OVER -> Unit
        }
        return actions
    }

    fun getPlayableCardsForPlayer(state: GameState, playerId: Int): Set<Card> {
        return getLegalActions(state, playerId).mapNotNull { action ->
            when (action) {
                is GameAction.Attack -> action.card
                is GameAction.ThrowIn -> action.card
                is GameAction.Defend -> action.card
                is GameAction.Transfer -> action.card
                is GameAction.Proezdnoy -> action.trumpCard
                else -> null
            }
        }.toSet()
    }

    fun getLegalTargetsForCard(state: GameState, playerId: Int, card: Card): List<GameAction> {
        return getLegalActions(state, playerId).filter { action ->
            when (action) {
                is GameAction.Attack -> action.card == card
                is GameAction.ThrowIn -> action.card == card
                is GameAction.Defend -> action.card == card
                is GameAction.Transfer -> action.card == card
                is GameAction.Proezdnoy -> action.trumpCard == card
                else -> false
            }
        }
    }

    fun applyAction(state: GameState, action: GameAction): GameState {
        val legal = getLegalActions(state, action.playerId)
        require(action in legal) {
            "Illegal action $action for player ${action.playerId} in phase ${state.phase} (active=${state.activePlayerId})"
        }

        val events = mutableListOf<GameEvent>()
        var next = state.copy(lastEvents = emptyList())

        when (action) {
            is GameAction.Attack -> {
                next = removeCardFromHand(next, action.playerId, action.card)
                val newTable = next.table + TableSlot(attackCard = action.card, attackerId = action.playerId)
                events.add(GameEvent(GameEventType.CARD_ATTACKED, playerId = action.playerId, card = action.card))
                next = next.copy(
                    table = newTable,
                    phase = TurnPhase.DEFENSE,
                    activePlayerId = next.defenderId,
                    passedThrowers = emptySet()
                )
                next = checkMidRoundPlayerOut(next, action.playerId, events)
                next = checkImmediateGameOverOnLastAttack(next, events)
            }

            is GameAction.ThrowIn -> {
                next = removeCardFromHand(next, action.playerId, action.card)
                val newTable = next.table + TableSlot(attackCard = action.card, attackerId = action.playerId)
                events.add(GameEvent(GameEventType.CARD_THROWN_IN, playerId = action.playerId, card = action.card))
                next = next.copy(
                    table = newTable,
                    passedThrowers = emptySet()
                )
                next = checkMidRoundPlayerOut(next, action.playerId, events)

                if (next.defenderTaking) {
                    next = advanceThrowInOrFinishRound(next, events)
                } else {
                    next = next.copy(
                        phase = TurnPhase.DEFENSE,
                        activePlayerId = next.defenderId
                    )
                    next = checkImmediateGameOverOnLastAttack(next, events)
                }
            }

            is GameAction.Defend -> {
                val targetSlot = next.table[action.slotIndex]
                next = removeCardFromHand(next, action.playerId, action.card)
                val updatedTable = next.table.toMutableList()
                updatedTable[action.slotIndex] = targetSlot.copy(
                    defenseCard = action.card,
                    defenderId = action.playerId
                )
                events.add(
                    GameEvent(
                        GameEventType.CARD_DEFENDED,
                        playerId = action.playerId,
                        card = action.card,
                        targetCard = targetSlot.attackCard
                    )
                )
                next = next.copy(table = updatedTable)
                next = checkMidRoundPlayerOut(next, action.playerId, events)

                if (next.undefendedSlotIndices().isEmpty()) {
                    val defender = next.getPlayer(next.defenderId)
                    if (defender.hand.isEmpty() || next.table.size >= next.maxAttackCardsThisRound()) {
                        next = finishRoundBito(next, events)
                    } else {
                        next = next.copy(
                            phase = TurnPhase.ATTACK,
                            passedThrowers = emptySet()
                        )
                        next = advanceThrowInOrFinishRound(next, events)
                    }
                } else {
                    next = next.copy(
                        phase = TurnPhase.DEFENSE,
                        activePlayerId = next.defenderId
                    )
                }
            }

            is GameAction.Transfer -> {
                val oldDefenderId = next.defenderId
                val newDefenderId = findNextDefender(next.players, oldDefenderId, next.isTeamMode)!!
                next = removeCardFromHand(next, oldDefenderId, action.card)
                val newTable = next.table + TableSlot(attackCard = action.card, attackerId = oldDefenderId)
                events.add(
                    GameEvent(
                        GameEventType.TRANSFERRED,
                        playerId = oldDefenderId,
                        targetPlayerId = newDefenderId,
                        card = action.card
                    )
                )
                next = next.copy(
                    table = newTable,
                    attackerId = oldDefenderId,
                    defenderId = newDefenderId,
                    defenderInitialHandSize = next.getPlayer(newDefenderId).hand.size,
                    activePlayerId = newDefenderId,
                    phase = TurnPhase.DEFENSE,
                    passedThrowers = emptySet()
                )
                next = checkMidRoundPlayerOut(next, oldDefenderId, events)
                next = checkImmediateGameOverOnLastAttack(next, events)
            }

            is GameAction.Proezdnoy -> {
                val oldDefenderId = next.defenderId
                val newDefenderId = findNextDefender(next.players, oldDefenderId, next.isTeamMode)!!
                events.add(
                    GameEvent(
                        GameEventType.PROEZDNOY_USED,
                        playerId = oldDefenderId,
                        targetPlayerId = newDefenderId,
                        card = action.trumpCard
                    )
                )
                next = next.copy(
                    attackerId = oldDefenderId,
                    defenderId = newDefenderId,
                    defenderInitialHandSize = next.getPlayer(newDefenderId).hand.size,
                    activePlayerId = newDefenderId,
                    phase = TurnPhase.DEFENSE,
                    passedThrowers = emptySet(),
                    proezdnoyUsedThisRound = true
                )
            }

            is GameAction.Take -> {
                events.add(GameEvent(GameEventType.DEFENDER_DECLARED_TAKE, playerId = action.playerId))
                if (next.rules.allowThrowInAfterTake && next.table.size < next.maxAttackCardsThisRound()) {
                    next = next.copy(
                        defenderTaking = true,
                        phase = TurnPhase.THROW_IN_AFTER_TAKE,
                        passedThrowers = emptySet()
                    )
                    next = advanceThrowInOrFinishRound(next, events)
                } else {
                    next = next.copy(defenderTaking = true)
                    next = finishRoundTake(next, events)
                }
            }

            is GameAction.Pass -> {
                events.add(GameEvent(GameEventType.PLAYER_PASSED, playerId = action.playerId))
                next = next.copy(passedThrowers = next.passedThrowers + action.playerId)
                next = advanceThrowInOrFinishRound(next, events)
            }
        }

        return next.copy(lastEvents = events)
    }

    private fun removeCardFromHand(state: GameState, playerId: Int, card: Card): GameState {
        val updatedPlayers = state.players.map { p ->
            if (p.id == playerId) {
                val idx = p.hand.indexOf(card)
                val newHand = if (idx >= 0) p.hand.toMutableList().apply { removeAt(idx) } else p.hand
                p.copy(hand = newHand)
            } else p
        }
        return state.copy(players = updatedPlayers)
    }

    private fun checkMidRoundPlayerOut(
        state: GameState,
        playerId: Int,
        events: MutableList<GameEvent>
    ): GameState {
        if (state.deck.isNotEmpty()) return state
        val p = state.getPlayer(playerId)
        if (!p.isOut && p.hand.isEmpty()) {
            val order = state.nextFinishOrder
            val updated = state.players.map {
                if (it.id == playerId) it.copy(isOut = true, finishOrder = order) else it
            }
            events.add(GameEvent(GameEventType.PLAYER_OUT, playerId = playerId))
            return state.copy(players = updated, nextFinishOrder = order + 1)
        }
        return state
    }

    /**
     * Ends the game immediately when the attacker has gone out on an empty deck,
     * only the defender (or defender's team) remains active, and neither a draw nor pogony is possible.
     */
    private fun checkImmediateGameOverOnLastAttack(
        state: GameState,
        events: MutableList<GameEvent>
    ): GameState {
        if (state.deck.isNotEmpty() || state.phase != TurnPhase.DEFENSE) return state
        val active = state.activePlayers()
        val defender = state.getPlayer(state.defenderId)

        val onlyDefenderSideRemains = if (state.isTeamMode) {
            active.isNotEmpty() && active.all { it.teamId == defender.teamId }
        } else {
            active.size == 1 && active.first().id == defender.id
        }
        if (!onlyDefenderSideRemains) return state

        val undefendedCount = state.undefendedSlotIndices().size
        val drawPossible = if (state.isTeamMode) {
            active.size == 1 && defender.hand.size == undefendedCount
        } else {
            defender.hand.size == undefendedCount
        }
        if (drawPossible) return state

        val pogonyRank = state.rules.deckSize.pogonyRank()
        val pogonyThreat = state.rules.allowPogony &&
            state.table.isNotEmpty() &&
            state.table.all { !it.isDefended && it.attackCard.rank == pogonyRank }
        if (pogonyThreat) return state

        return checkGameOver(state, events, pogonyCountCandidate = 0)
    }

    private fun advanceThrowInOrFinishRound(
        state: GameState,
        events: MutableList<GameEvent>
    ): GameState {
        if (state.table.size >= state.maxAttackCardsThisRound()) {
            return if (state.defenderTaking) finishRoundTake(state, events) else finishRoundBito(state, events)
        }

        val eligible = getEligibleThrowers(state)
        val ranks = state.tableRanks()
        val defender = state.getPlayer(state.defenderId)
        val undefendedCount = state.undefendedSlotIndices().size

        for (throwerId in eligible) {
            if (throwerId in state.passedThrowers) continue
            val thrower = state.getPlayer(throwerId)
            val canAddMore = state.defenderTaking || undefendedCount < defender.hand.size
            val hasMatchingCard = canAddMore && thrower.hand.any { it.rank in ranks }
            if (hasMatchingCard) {
                return state.copy(
                    activePlayerId = throwerId,
                    phase = if (state.defenderTaking) TurnPhase.THROW_IN_AFTER_TAKE else TurnPhase.ATTACK
                )
            }
        }

        return if (state.defenderTaking) {
            finishRoundTake(state, events)
        } else {
            finishRoundBito(state, events)
        }
    }

    private fun finishRoundBito(state: GameState, events: MutableList<GameEvent>): GameState {
        val tableCards = state.table.flatMap { listOfNotNull(it.attackCard, it.defenseCard) }
        events.add(GameEvent(GameEventType.ROUND_BITO, count = tableCards.size))

        val afterDraw = drawCardsAfterRound(
            state.copy(
                discardPile = state.discardPile + tableCards,
                table = emptyList(),
                firstBitoHappened = true,
                defenderTaking = false,
                passedThrowers = emptySet(),
                proezdnoyUsedThisRound = false
            ),
            events
        )

        val checked = checkGameOver(afterDraw, events, pogonyCountCandidate = 0)
        if (checked.phase == TurnPhase.GAME_OVER) return checked

        val nextAttacker = if (!checked.getPlayer(checked.defenderId).isOut) {
            checked.defenderId
        } else {
            findNextActivePlayer(checked.players, checked.defenderId) ?: checked.activePlayers().first().id
        }
        val nextDefender = findNextDefender(checked.players, nextAttacker, checked.isTeamMode)
            ?: findNextActivePlayer(checked.players, nextAttacker)!!

        return checked.copy(
            attackerId = nextAttacker,
            defenderId = nextDefender,
            activePlayerId = nextAttacker,
            defenderInitialHandSize = checked.getPlayer(nextDefender).hand.size,
            phase = TurnPhase.ATTACK,
            roundNumber = checked.roundNumber + 1
        )
    }

    private fun finishRoundTake(state: GameState, events: MutableList<GameEvent>): GameState {
        val pogonyCandidate = computePogonyCandidate(state)
        val tableCards = state.table.flatMap { listOfNotNull(it.attackCard, it.defenseCard) }
        events.add(
            GameEvent(
                GameEventType.DEFENDER_TOOK_CARDS,
                playerId = state.defenderId,
                count = tableCards.size
            )
        )

        val updatedPlayers = state.players.map { p ->
            if (p.id == state.defenderId) p.copy(hand = p.hand + tableCards) else p
        }

        val afterDraw = drawCardsAfterRound(
            state.copy(
                players = updatedPlayers,
                table = emptyList(),
                defenderTaking = false,
                passedThrowers = emptySet(),
                proezdnoyUsedThisRound = false
            ),
            events
        )

        val checked = checkGameOver(afterDraw, events, pogonyCountCandidate = pogonyCandidate)
        if (checked.phase == TurnPhase.GAME_OVER) return checked

        val nextAttacker = findNextActivePlayer(checked.players, checked.defenderId)
            ?: checked.activePlayers().first().id
        val nextDefender = findNextDefender(checked.players, nextAttacker, checked.isTeamMode)
            ?: findNextActivePlayer(checked.players, nextAttacker)!!

        return checked.copy(
            attackerId = nextAttacker,
            defenderId = nextDefender,
            activePlayerId = nextAttacker,
            defenderInitialHandSize = checked.getPlayer(nextDefender).hand.size,
            phase = TurnPhase.ATTACK,
            roundNumber = checked.roundNumber + 1
        )
    }

    /**
     * Evaluates whether the current Take round qualifies for Pogony:
     * - allowPogony is enabled
     * - deck is empty
     * - defender did not defend any card on table (all slots undefended)
     * - all attacking/thrown-in cards in this finishing round are of pogonyRank
     *   (Rank.NINE for 24-card deck, Rank.SIX for 36/52-card decks, including trump suit)
     * - at least one attacking player who played those cards is now out of cards (hand empty)
     */
    private fun computePogonyCandidate(state: GameState): Int {
        if (!state.rules.allowPogony) return 0
        if (state.deck.isNotEmpty()) return 0
        if (state.table.isEmpty()) return 0
        if (state.table.any { it.isDefended }) return 0

        val pogonyRank = state.rules.deckSize.pogonyRank()
        if (!state.table.all { it.attackCard.rank == pogonyRank }) return 0

        val attackerIds = state.table.map { it.attackerId }.toSet()
        val anyAttackerFinished = attackerIds.any { id ->
            val p = state.getPlayer(id)
            p.isOut || p.hand.isEmpty()
        }
        return if (anyAttackerFinished) state.table.size else 0
    }

    private fun drawCardsAfterRound(state: GameState, events: MutableList<GameEvent>): GameState {
        val deck = state.deck.toMutableList()
        val players = state.players.toMutableList()
        val n = players.size

        val drawOrder = mutableListOf<Int>()
        drawOrder.add(state.attackerId)
        for (offset in 1 until n) {
            val id = (state.attackerId + offset) % n
            if (id != state.defenderId && id != state.attackerId) {
                drawOrder.add(id)
            }
        }
        drawOrder.add(state.defenderId)

        for (id in drawOrder) {
            val p = players[id]
            if (p.isOut) continue
            val hand = p.hand.toMutableList()
            while (hand.size < 6 && deck.isNotEmpty()) {
                hand.add(deck.removeAt(0))
            }
            players[id] = p.copy(hand = hand)
        }

        val newTrumpCard = if (deck.isEmpty()) null else state.trumpCard

        var finishOrder = state.nextFinishOrder
        if (deck.isEmpty()) {
            for (i in players.indices) {
                val p = players[i]
                if (!p.isOut && p.hand.isEmpty()) {
                    players[i] = p.copy(isOut = true, finishOrder = finishOrder++)
                    events.add(GameEvent(GameEventType.PLAYER_OUT, playerId = p.id))
                }
            }
        }

        return state.copy(
            players = players,
            deck = deck,
            trumpCard = newTrumpCard,
            nextFinishOrder = finishOrder
        )
    }

    private fun checkGameOver(
        state: GameState,
        events: MutableList<GameEvent>,
        pogonyCountCandidate: Int
    ): GameState {
        val active = state.activePlayers()
        val finishOrderIds = state.players
            .filter { it.finishOrder != null }
            .sortedBy { it.finishOrder }
            .map { it.id }

        if (state.isTeamMode) {
            val team0Active = active.any { it.teamId == 0 }
            val team1Active = active.any { it.teamId == 1 }

            if (!team0Active && !team1Active) {
                events.add(GameEvent(GameEventType.GAME_OVER_DRAW))
                return state.copy(
                    phase = TurnPhase.GAME_OVER,
                    gameResult = GameResult(
                        isDraw = true,
                        loserId = null,
                        winningTeamId = null,
                        losingTeamId = null,
                        finishOrderIds = finishOrderIds,
                        pogonyCount = 0
                    )
                )
            }
            if (!team0Active || !team1Active) {
                val winningTeam = if (!team0Active) 0 else 1
                val losingTeam = 1 - winningTeam
                val loserId = active.firstOrNull { it.teamId == losingTeam }?.id
                val defenderTeam = state.getPlayer(state.defenderId).teamId
                val pogonyCount = if (defenderTeam == losingTeam) pogonyCountCandidate else 0

                val eventType = when {
                    pogonyCount >= 2 && winningTeam == 0 -> GameEventType.GAME_OVER_POGONY_DOUBLE_WIN
                    pogonyCount == 1 && winningTeam == 0 -> GameEventType.GAME_OVER_POGONY_WIN
                    pogonyCount >= 1 && winningTeam != 0 -> GameEventType.GAME_OVER_POGONY_LOSE
                    winningTeam == 0 -> GameEventType.GAME_OVER_WIN
                    else -> GameEventType.GAME_OVER_LOSE
                }
                events.add(GameEvent(eventType, playerId = loserId, count = pogonyCount))
                return state.copy(
                    phase = TurnPhase.GAME_OVER,
                    lastLoserId = loserId,
                    gameResult = GameResult(
                        isDraw = false,
                        loserId = loserId,
                        winningTeamId = winningTeam,
                        losingTeamId = losingTeam,
                        finishOrderIds = finishOrderIds,
                        pogonyCount = pogonyCount
                    )
                )
            }
            return state
        } else {
            if (active.isEmpty()) {
                events.add(GameEvent(GameEventType.GAME_OVER_DRAW))
                return state.copy(
                    phase = TurnPhase.GAME_OVER,
                    gameResult = GameResult(
                        isDraw = true,
                        loserId = null,
                        winningTeamId = null,
                        losingTeamId = null,
                        finishOrderIds = finishOrderIds,
                        pogonyCount = 0
                    )
                )
            }
            if (active.size == 1) {
                val loser = active.first()
                val pogonyCount = if (loser.id == state.defenderId) pogonyCountCandidate else 0
                val eventType = when {
                    pogonyCount >= 2 && loser.id != 0 -> GameEventType.GAME_OVER_POGONY_DOUBLE_WIN
                    pogonyCount == 1 && loser.id != 0 -> GameEventType.GAME_OVER_POGONY_WIN
                    pogonyCount >= 1 && loser.id == 0 -> GameEventType.GAME_OVER_POGONY_LOSE
                    loser.id == 0 -> GameEventType.GAME_OVER_LOSE
                    else -> GameEventType.GAME_OVER_WIN
                }
                events.add(GameEvent(eventType, playerId = loser.id, count = pogonyCount))
                return state.copy(
                    phase = TurnPhase.GAME_OVER,
                    lastLoserId = loser.id,
                    gameResult = GameResult(
                        isDraw = false,
                        loserId = loser.id,
                        winningTeamId = null,
                        losingTeamId = null,
                        finishOrderIds = finishOrderIds + loser.id,
                        pogonyCount = pogonyCount
                    )
                )
            }
            return state
        }
    }

    fun sortHandSmart(
        hand: List<Card>,
        trumpSuit: Suit,
        sortMode: HandSortMode,
        playableCards: Set<Card>,
        playableFirst: Boolean
    ): List<Card> {
        if (!playableFirst || playableCards.isEmpty() || playableCards.size >= hand.size) {
            return sortHand(hand, trumpSuit, sortMode)
        }
        val playable = hand.filter { it in playableCards }.sortedWith(
            compareBy<Card> { if (it.suit == trumpSuit) 1 else 0 }
                .thenBy { it.rank.value }
                .thenBy { it.suit.sortOrder }
        )
        val rest = hand.filter { it !in playableCards }
        val sortedRest = sortHand(rest, trumpSuit, sortMode)
        return playable + sortedRest
    }

    fun sortHand(hand: List<Card>, trumpSuit: Suit, sortMode: HandSortMode): List<Card> {
        return when (sortMode) {
            HandSortMode.NONE -> hand
            HandSortMode.BY_RANK -> hand.sortedWith(
                compareBy<Card> { if (it.suit == trumpSuit) 1 else 0 }
                    .thenBy { it.rank.value }
                    .thenBy { it.suit.sortOrder }
            )
            HandSortMode.BY_SUIT_TRUMP_RIGHT -> hand.sortedWith(
                compareBy<Card> { if (it.suit == trumpSuit) 1 else 0 }
                    .thenBy { it.suit.sortOrder }
                    .thenBy { it.rank.value }
            )
        }
    }
}
