package tj.durak.game.ai

import tj.durak.game.engine.*
import kotlin.random.Random

object BotEngine {

    fun chooseAction(
        state: GameState,
        playerId: Int,
        difficulty: BotDifficulty = state.rules.botDifficulty,
        random: Random = Random.Default
    ): GameAction {
        val legal = DurakEngine.getLegalActions(state, playerId)
        require(legal.isNotEmpty()) { "No legal actions for bot $playerId" }
        if (legal.size == 1) return legal.first()

        return when (difficulty) {
            BotDifficulty.NOVICE -> chooseNovice(state, legal, random)
            BotDifficulty.EASY -> chooseEasy(state, legal, random)
            BotDifficulty.MEDIUM -> chooseMedium(state, playerId, legal)
            BotDifficulty.HARD -> chooseHard(state, playerId, legal)
            BotDifficulty.MASTER -> chooseMaster(state, playerId, legal)
        }
    }

    private fun cardValue(card: Card, trumpSuit: Suit, deckRemaining: Int): Int {
        val isTrump = card.suit == trumpSuit
        val trumpBonus = if (deckRemaining > 8) 18 else 14
        return card.rank.value + if (isTrump) trumpBonus else 0
    }

    // Level 1: Novice — simple, occasionally suboptimal
    private fun chooseNovice(state: GameState, legal: List<GameAction>, random: Random): GameAction {
        val proezdnoy = legal.filterIsInstance<GameAction.Proezdnoy>()
        if (proezdnoy.isNotEmpty() && random.nextFloat() < 0.35f) return proezdnoy.first()

        val transfers = legal.filterIsInstance<GameAction.Transfer>()
        if (transfers.isNotEmpty() && random.nextFloat() < 0.3f) return transfers.random(random)

        val attacks = legal.filterIsInstance<GameAction.Attack>()
        if (attacks.isNotEmpty()) {
            // 55% chance to pick among lowest 3 cards, 45% random
            return if (random.nextFloat() < 0.55f) {
                attacks.sortedBy { cardValue(it.card, state.trumpSuit, state.deck.size) }
                    .take(3).random(random)
            } else {
                attacks.random(random)
            }
        }

        val defends = legal.filterIsInstance<GameAction.Defend>()
        if (defends.isNotEmpty()) {
            // Novice occasionally gives up and takes even when able to defend (15% chance if only trumps beat)
            val nonTrumpDefends = defends.filter { it.card.suit != state.trumpSuit }
            if (nonTrumpDefends.isEmpty() && random.nextFloat() < 0.18f) {
                legal.filterIsInstance<GameAction.Take>().firstOrNull()?.let { return it }
            }
            return defends.random(random)
        }

        val throwIns = legal.filterIsInstance<GameAction.ThrowIn>()
        if (throwIns.isNotEmpty()) {
            val nonTrump = throwIns.filter { it.card.suit != state.trumpSuit }
            if (nonTrump.isNotEmpty() && random.nextFloat() < 0.7f) return nonTrump.random(random)
            if (random.nextFloat() < 0.25f) return throwIns.random(random)
            return legal.filterIsInstance<GameAction.Pass>().firstOrNull() ?: legal.first()
        }

        return legal.first()
    }

    // Level 2: Easy — basic understanding of trumps and ranks
    private fun chooseEasy(state: GameState, legal: List<GameAction>, random: Random): GameAction {
        legal.filterIsInstance<GameAction.Proezdnoy>().firstOrNull()?.let { return it }

        val transfers = legal.filterIsInstance<GameAction.Transfer>()
            .filter { it.card.suit != state.trumpSuit }
        if (transfers.isNotEmpty() && random.nextFloat() < 0.65f) {
            return transfers.minBy { it.card.rank.value }
        }

        val attacks = legal.filterIsInstance<GameAction.Attack>()
        if (attacks.isNotEmpty()) {
            return attacks.minBy { cardValue(it.card, state.trumpSuit, state.deck.size) }
        }

        val defends = legal.filterIsInstance<GameAction.Defend>()
        if (defends.isNotEmpty()) {
            return defends.minBy { cardValue(it.card, state.trumpSuit, state.deck.size) }
        }

        val throwIns = legal.filterIsInstance<GameAction.ThrowIn>()
        if (throwIns.isNotEmpty()) {
            val cheap = throwIns.filter { it.card.suit != state.trumpSuit && it.card.rank.value <= Rank.QUEEN.value }
            if (cheap.isNotEmpty()) return cheap.minBy { it.card.rank.value }
            return legal.filterIsInstance<GameAction.Pass>().firstOrNull() ?: legal.first()
        }

        return legal.first()
    }

    // Level 3: Medium — balanced, protects trumps early, defends with existing table ranks
    private fun chooseMedium(state: GameState, playerId: Int, legal: List<GameAction>): GameAction {
        val deckSize = state.deck.size
        val tableRanks = state.tableRanks()
        val player = state.getPlayer(playerId)

        // Proezdnoy is always free and strong
        legal.filterIsInstance<GameAction.Proezdnoy>().firstOrNull()?.let { return it }

        // Transfer with non-trump or low trump when safe
        val transfers = legal.filterIsInstance<GameAction.Transfer>()
        if (transfers.isNotEmpty()) {
            val bestTransfer = transfers.minBy { cardValue(it.card, state.trumpSuit, deckSize) }
            if (bestTransfer.card.suit != state.trumpSuit || bestTransfer.card.rank.value <= Rank.TEN.value || deckSize == 0) {
                return bestTransfer
            }
        }

        val attacks = legal.filterIsInstance<GameAction.Attack>()
        if (attacks.isNotEmpty()) {
            // Prefer attacking with a low card that we have a pair of (to throw in!), else lowest non-trump
            val rankCounts = player.hand.groupingBy { it.rank }.eachCount()
            return attacks.minBy { act ->
                val base = cardValue(act.card, state.trumpSuit, deckSize)
                val pairBonus = if ((rankCounts[act.card.rank] ?: 0) >= 2 && act.card.suit != state.trumpSuit) -3 else 0
                base + pairBonus
            }
        }

        val defends = legal.filterIsInstance<GameAction.Defend>()
        if (defends.isNotEmpty()) {
            // Prefer defending with a card whose rank is already on table (doesn't introduce new throw-in ranks)
            val bestDefend = defends.minBy { act ->
                val base = cardValue(act.card, state.trumpSuit, deckSize)
                val rankBonus = if (act.card.rank in tableRanks) -3 else 0
                base + rankBonus
            }
            // If deck is still big and we'd have to burn Ace/King trump on a small table, consider taking
            if (deckSize > 10 && state.table.size <= 2 && bestDefend.card.suit == state.trumpSuit &&
                bestDefend.card.rank.value >= Rank.KING.value && player.hand.size <= 5
            ) {
                legal.filterIsInstance<GameAction.Take>().firstOrNull()?.let { return it }
            }
            return bestDefend
        }

        val throwIns = legal.filterIsInstance<GameAction.ThrowIn>()
        if (throwIns.isNotEmpty()) {
            val maxThrowValue = when {
                deckSize == 0 -> 40 // endgame: shed everything!
                state.defenderTaking -> 11 // don't feed Aces/Kings/Trumps when defender takes
                deckSize > 10 -> 12
                else -> 14
            }
            val good = throwIns.filter { cardValue(it.card, state.trumpSuit, deckSize) <= maxThrowValue }
            if (good.isNotEmpty()) return good.minBy { cardValue(it.card, state.trumpSuit, deckSize) }
            return legal.filterIsInstance<GameAction.Pass>().firstOrNull() ?: legal.first()
        }

        return legal.first()
    }

    // Level 4: Hard — tracks discarded cards, strategic take/defend, strong attack selection
    private fun chooseHard(state: GameState, playerId: Int, legal: List<GameAction>): GameAction {
        val deckSize = state.deck.size
        val player = state.getPlayer(playerId)
        val tableRanks = state.tableRanks()
        val seenCards = (state.discardPile + state.table.flatMap { listOfNotNull(it.attackCard, it.defenseCard) } + player.hand).toSet()
        val unseenTrumps = Rank.forDeckSize(state.rules.deckSize)
            .map { Card(state.trumpSuit, it) }
            .count { it !in seenCards }

        // Always use Proezdnoy if available
        legal.filterIsInstance<GameAction.Proezdnoy>().firstOrNull()?.let { return it }

        // Transfer if non-trump or if defending would cost more than transferring
        val transfers = legal.filterIsInstance<GameAction.Transfer>()
        if (transfers.isNotEmpty()) {
            val bestTransfer = transfers.minBy { cardValue(it.card, state.trumpSuit, deckSize) }
            val defends = legal.filterIsInstance<GameAction.Defend>()
            val cheapestDefendCost = defends.minOfOrNull { cardValue(it.card, state.trumpSuit, deckSize) } ?: 99
            if (bestTransfer.card.suit != state.trumpSuit ||
                cardValue(bestTransfer.card, state.trumpSuit, deckSize) <= cheapestDefendCost + 2
            ) {
                return bestTransfer
            }
        }

        val attacks = legal.filterIsInstance<GameAction.Attack>()
        if (attacks.isNotEmpty()) {
            val rankCounts = player.hand.groupingBy { it.rank }.eachCount()
            val defender = state.getPlayer(state.defenderId)
            return attacks.minBy { act ->
                var score = cardValue(act.card, state.trumpSuit, deckSize)
                // Prefer pairs of non-trumps to pressure defender
                if (act.card.suit != state.trumpSuit && (rankCounts[act.card.rank] ?: 0) >= 2) {
                    score -= 4
                }
                // In endgame with few unseen trumps, leading a high non-trump can force a take
                if (deckSize == 0 && unseenTrumps <= 1 && act.card.suit != state.trumpSuit && defender.hand.size <= 3) {
                    score -= (act.card.rank.value - 8)
                }
                score
            }
        }

        val defends = legal.filterIsInstance<GameAction.Defend>()
        if (defends.isNotEmpty()) {
            val bestDefend = defends.minBy { act ->
                var score = cardValue(act.card, state.trumpSuit, deckSize)
                if (act.card.rank in tableRanks) score -= 4
                // Prefer beating lowest undefended slot with exact minimal card
                val slotAttack = state.table[act.slotIndex].attackCard
                score += (act.card.rank.value - slotAttack.rank.value) / 2
                score
            }

            // Evaluate Take vs Defend in early/mid game
            val canBeatAll = canDefendAllUndefended(state, player.hand)
            if (!canBeatAll && deckSize > 0) {
                // Don't waste cards defending if we'll have to take anyway!
                legal.filterIsInstance<GameAction.Take>().firstOrNull()?.let { return it }
            }

            if (deckSize > 8 && bestDefend.card.suit == state.trumpSuit && bestDefend.card.rank.value >= Rank.QUEEN.value) {
                val tableTotalCards = state.table.size * 2 - state.undefendedSlotIndices().size
                if (tableTotalCards <= 3 && player.hand.size <= 6) {
                    legal.filterIsInstance<GameAction.Take>().firstOrNull()?.let { return it }
                }
            }
            return bestDefend
        }

        val throwIns = legal.filterIsInstance<GameAction.ThrowIn>()
        if (throwIns.isNotEmpty()) {
            // If throwing in empties our hand in endgame, always do it!
            if (deckSize == 0 && player.hand.size == 1) return throwIns.first()

            val threshold = when {
                deckSize == 0 -> 35
                state.defenderTaking -> 10 // only throw junk when defender takes
                deckSize <= 6 -> 16
                else -> 12
            }
            val candidates = throwIns.filter { cardValue(it.card, state.trumpSuit, deckSize) <= threshold }
            if (candidates.isNotEmpty()) {
                return candidates.minBy { cardValue(it.card, state.trumpSuit, deckSize) }
            }
            return legal.filterIsInstance<GameAction.Pass>().firstOrNull() ?: legal.first()
        }

        return legal.first()
    }

    // Level 5: Master — card counting, endgame planning, and 2v2 partner cooperation
    private fun chooseMaster(state: GameState, playerId: Int, legal: List<GameAction>): GameAction {
        val deckSize = state.deck.size
        val player = state.getPlayer(playerId)
        val tableRanks = state.tableRanks()
        val seenCards = (state.discardPile + state.table.flatMap { listOfNotNull(it.attackCard, it.defenseCard) } + player.hand).toSet()
        val allDeckRanks = Rank.forDeckSize(state.rules.deckSize)
        val unseenCards = buildList {
            for (s in Suit.entries) {
                for (r in allDeckRanks) {
                    val c = Card(s, r)
                    if (c !in seenCards) add(c)
                }
            }
        }
        val unseenTrumps = unseenCards.filter { it.suit == state.trumpSuit }
        val highestUnseenTrump = unseenTrumps.maxOfOrNull { it.rank.value } ?: 0

        // 2v2 partner awareness
        val teammate = if (state.isTeamMode) {
            state.players.firstOrNull { it.id != playerId && it.teamId == player.teamId }
        } else null
        val teammateNearlyOut = teammate != null && !teammate.isOut && teammate.hand.size <= 2 && deckSize == 0

        // Proezdnoy is always optimal
        legal.filterIsInstance<GameAction.Proezdnoy>().firstOrNull()?.let { return it }

        // Strategic Transfer
        val transfers = legal.filterIsInstance<GameAction.Transfer>()
        if (transfers.isNotEmpty()) {
            val bestTransfer = transfers.minBy { cardValue(it.card, state.trumpSuit, deckSize) }
            // In endgame, transferring when holding only 1-2 cards can win immediately
            if (deckSize == 0 && player.hand.size <= 2) return bestTransfer
            if (bestTransfer.card.suit != state.trumpSuit) return bestTransfer
            if (bestTransfer.card.rank.value < highestUnseenTrump && deckSize <= 8) return bestTransfer
        }

        val attacks = legal.filterIsInstance<GameAction.Attack>()
        if (attacks.isNotEmpty()) {
            val rankCounts = player.hand.groupingBy { it.rank }.eachCount()
            val defender = state.getPlayer(state.defenderId)

            // Endgame winning check: if we have 2 cards and 1 is guaranteed unbeatable, lead the weaker one first
            if (deckSize == 0 && player.hand.size == 2) {
                val sorted = attacks.sortedBy { cardValue(it.card, state.trumpSuit, 0) }
                return sorted.first()
            }

            return attacks.minBy { act ->
                val c = act.card
                var score = cardValue(c, state.trumpSuit, deckSize)
                val dupes = rankCounts[c.rank] ?: 1

                // Pairs/triples of low-mid non-trumps are devastating attacks
                if (c.suit != state.trumpSuit && dupes >= 2) score -= (dupes * 3)

                // Count how many unseen cards can beat this card without using a trump
                val nonTrumpBeaters = unseenCards.count { it.suit == c.suit && it.rank.value > c.rank.value }
                if (deckSize <= 6 && c.suit != state.trumpSuit && nonTrumpBeaters == 0) {
                    // Forces defender to spend a trump or take!
                    score -= 4
                }

                // In 2v2, if teammate is nearly out, pressure defender aggressively
                if (teammateNearlyOut && defender.hand.size <= 3) {
                    score -= 3
                }

                // Avoid leading our highest master trump early
                if (c.suit == state.trumpSuit && c.rank.value > highestUnseenTrump && deckSize > 0) {
                    score += 12
                }
                score
            }
        }

        val defends = legal.filterIsInstance<GameAction.Defend>()
        if (defends.isNotEmpty()) {
            // Check if we can cleanly defend ALL currently undefended slots
            val canBeatAll = canDefendAllUndefended(state, player.hand)
            if (!canBeatAll) {
                // Unless defending empties our hand in endgame (impossible if undefended > hand), take immediately
                legal.filterIsInstance<GameAction.Take>().firstOrNull()?.let { return it }
            }

            val bestDefend = defends.minBy { act ->
                val c = act.card
                var score = cardValue(c, state.trumpSuit, deckSize)
                // Strongly prefer matching a rank already on the table so we don't open new throw-in ranks
                if (c.rank in tableRanks) score -= 5
                // Penalize creating a rank that still has many unseen copies in early/mid game
                val unseenSameRank = unseenCards.count { it.rank == c.rank }
                if (c.rank !in tableRanks && deckSize > 0) {
                    score += unseenSameRank
                }
                // Protect master trump (higher than all unseen trumps)
                if (c.suit == state.trumpSuit && c.rank.value > highestUnseenTrump && deckSize > 0) {
                    score += 10
                }
                score
            }

            // Smart take decision: in early game, if defending forces burning a master trump for <=2 cards, take
            if (deckSize > 6 && bestDefend.card.suit == state.trumpSuit &&
                bestDefend.card.rank.value > highestUnseenTrump && state.table.size <= 2 && player.hand.size <= 5
            ) {
                legal.filterIsInstance<GameAction.Take>().firstOrNull()?.let { return it }
            }
            return bestDefend
        }

        val throwIns = legal.filterIsInstance<GameAction.ThrowIn>()
        if (throwIns.isNotEmpty()) {
            // Always finish the game if throwing in clears hand in endgame!
            if (deckSize == 0 && player.hand.size == 1) return throwIns.first()

            val defender = state.getPlayer(state.defenderId)
            val threshold = when {
                deckSize == 0 && !state.defenderTaking -> 36
                deckSize == 0 && state.defenderTaking -> 12 // don't hand opponent strong cards in endgame!
                state.defenderTaking -> 9 // only feed low garbage when defender is taking
                teammateNearlyOut -> 18 // keep pressure up for team win
                defender.hand.size <= 2 -> 16
                deckSize > 12 -> 11
                else -> 14
            }

            val candidates = throwIns.filter { act ->
                val v = cardValue(act.card, state.trumpSuit, deckSize)
                val isMasterTrump = act.card.suit == state.trumpSuit && act.card.rank.value > highestUnseenTrump
                v <= threshold && !(isMasterTrump && state.defenderTaking)
            }
            if (candidates.isNotEmpty()) {
                return candidates.minBy { cardValue(it.card, state.trumpSuit, deckSize) }
            }
            return legal.filterIsInstance<GameAction.Pass>().firstOrNull() ?: legal.first()
        }

        return legal.first()
    }

    /**
     * Checks via greedy matching whether the defender's hand can cover all currently undefended slots.
     */
    private fun canDefendAllUndefended(state: GameState, hand: List<Card>): Boolean {
        val undefended = state.undefendedSlotIndices().map { state.table[it].attackCard }
            .sortedByDescending { cardValue(it, state.trumpSuit, state.deck.size) }
        val available = hand.sortedBy { cardValue(it, state.trumpSuit, state.deck.size) }.toMutableList()

        for (atk in undefended) {
            val idx = available.indexOfFirst { it.beats(atk, state.trumpSuit) }
            if (idx < 0) return false
            available.removeAt(idx)
        }
        return true
    }
}
