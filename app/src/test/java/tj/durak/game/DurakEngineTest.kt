package tj.durak.game

import org.junit.Assert.*
import org.junit.Test
import tj.durak.game.ai.BotEngine
import tj.durak.game.engine.*
import kotlin.random.Random

class DurakEngineTest {

    @Test
    fun testRuleValidationIncompatibleDeckAndPlayers() {
        val invalid = GameRules(deckSize = DeckSize.DECK_24, playerCount = 6)
        val res = DurakEngine.validateRules(invalid)
        assertFalse(res.isValid)
        assertEquals(4, res.maxAllowedPlayers)

        val valid = GameRules(deckSize = DeckSize.DECK_36, playerCount = 6)
        assertTrue(DurakEngine.validateRules(valid).isValid)

        val valid52 = GameRules(deckSize = DeckSize.DECK_52, playerCount = 6)
        assertTrue(DurakEngine.validateRules(valid52).isValid)
    }

    @Test
    fun testIsTeam2v2GetterForModes() {
        assertTrue(GameRules(mode = GameMode.TEAM_2V2, playerCount = 4).isTeam2v2)
        assertTrue(GameRules(mode = GameMode.BLUETOOTH, playerCount = 4, isTeam2v2Enabled = true).isTeam2v2)
        assertFalse(GameRules(mode = GameMode.BLUETOOTH, playerCount = 4, isTeam2v2Enabled = false).isTeam2v2)
        assertFalse(GameRules(mode = GameMode.VS_BOTS, playerCount = 4, isTeam2v2Enabled = false).isTeam2v2)
    }

    @Test
    fun testDeckSizesAndInitialDeal() {
        for (deckSize in DeckSize.entries) {
            val rules = GameRules(deckSize = deckSize, playerCount = 2)
            val state = DurakEngine.startNewGame(rules, listOf("A", "B"), random = Random(42))
            assertEquals(6, state.players[0].hand.size)
            assertEquals(6, state.players[1].hand.size)
            assertEquals(deckSize.cardCount - 12, state.deck.size)
            assertNotNull(state.trumpCard)
            assertEquals(state.deck.last(), state.trumpCard)
            assertEquals(state.trumpCard!!.suit, state.trumpSuit)
        }
    }

    @Test
    fun testFirstTurnLowestTrumpAndSubsequentTurnUnderLoser() {
        val rules = GameRules(deckSize = DeckSize.DECK_36, playerCount = 3)
        val state1 = DurakEngine.startNewGame(rules, listOf("P0", "P1", "P2"), random = Random(100))
        val lowestByPlayer = state1.players.map { p ->
            p.id to (p.hand.filter { it.suit == state1.trumpSuit }.minOfOrNull { it.rank.value } ?: Int.MAX_VALUE)
        }
        val expectedAttacker = lowestByPlayer.minBy { it.second }.first
        assertEquals(expectedAttacker, state1.attackerId)

        val state2 = DurakEngine.startNewGame(
            rules, listOf("P0", "P1", "P2"), previousLoserId = 2, random = Random(101)
        )
        assertEquals(1, state2.attackerId)
        assertEquals(2, state2.defenderId)
    }

    @Test
    fun testFirstBitoFiveCardLimitAndSixCardAfter() {
        val rules = GameRules(firstBitoFiveCards = true, playerCount = 2)
        val p0 = PlayerState(0, "P0", true, false, null, listOf(
            Card(Suit.SPADES, Rank.SIX), Card(Suit.HEARTS, Rank.SIX), Card(Suit.CLUBS, Rank.SIX),
            Card(Suit.SPADES, Rank.SEVEN), Card(Suit.HEARTS, Rank.SEVEN), Card(Suit.CLUBS, Rank.SEVEN)
        ))
        val p1 = PlayerState(1, "P1", false, true, null, listOf(
            Card(Suit.SPADES, Rank.EIGHT), Card(Suit.HEARTS, Rank.EIGHT), Card(Suit.CLUBS, Rank.EIGHT),
            Card(Suit.SPADES, Rank.NINE), Card(Suit.HEARTS, Rank.NINE), Card(Suit.CLUBS, Rank.NINE)
        ))
        val state = GameState(
            rules = rules,
            players = listOf(p0, p1),
            deck = emptyList(),
            trumpCard = null,
            trumpSuit = Suit.DIAMONDS,
            attackerId = 0,
            defenderId = 1,
            activePlayerId = 0,
            defenderInitialHandSize = 6,
            firstBitoHappened = false
        )
        assertEquals(5, state.maxAttackCardsThisRound())
        assertEquals(6, state.copy(firstBitoHappened = true).maxAttackCardsThisRound())
        assertEquals(3, state.copy(firstBitoHappened = true, defenderInitialHandSize = 3).maxAttackCardsThisRound())
    }

    @Test
    fun testPerevodnoyAndProezdnoy() {
        val rules = GameRules(
            variant = GameVariant.PEREVODNOY,
            withProezdnoy = true,
            playerCount = 3
        )
        val p0 = PlayerState(0, "P0", true, false, null, listOf(Card(Suit.SPADES, Rank.SIX), Card(Suit.CLUBS, Rank.TEN)))
        val p1 = PlayerState(1, "P1", false, true, null, listOf(Card(Suit.DIAMONDS, Rank.SIX), Card(Suit.HEARTS, Rank.ACE)))
        val p2 = PlayerState(2, "P2", false, true, null, listOf(Card(Suit.HEARTS, Rank.SIX), Card(Suit.CLUBS, Rank.KING), Card(Suit.SPADES, Rank.ACE)))

        var state = GameState(
            rules = rules,
            players = listOf(p0, p1, p2),
            deck = listOf(Card(Suit.DIAMONDS, Rank.SEVEN)),
            trumpCard = Card(Suit.DIAMONDS, Rank.SEVEN),
            trumpSuit = Suit.DIAMONDS,
            attackerId = 0,
            defenderId = 1,
            activePlayerId = 0,
            defenderInitialHandSize = 2
        )

        state = DurakEngine.applyAction(state, GameAction.Attack(0, Card(Suit.SPADES, Rank.SIX)))
        assertEquals(TurnPhase.DEFENSE, state.phase)
        assertEquals(1, state.activePlayerId)

        val legalP1 = DurakEngine.getLegalActions(state, 1)
        assertTrue(legalP1.any { it is GameAction.Proezdnoy && it.trumpCard == Card(Suit.DIAMONDS, Rank.SIX) })

        state = DurakEngine.applyAction(state, GameAction.Proezdnoy(1, Card(Suit.DIAMONDS, Rank.SIX)))
        assertTrue(Card(Suit.DIAMONDS, Rank.SIX) in state.getPlayer(1).hand)
        assertEquals(2, state.defenderId)
        assertEquals(1, state.attackerId)
        assertTrue(state.proezdnoyUsedThisRound)
        assertEquals(1, state.table.size)

        assertFalse(DurakEngine.canTransferWithCard(state, 2, Card(Suit.HEARTS, Rank.SIX)))
    }

    @Test
    fun testDrawWhenLastPlayersExitSameRound() {
        val rules = GameRules(playerCount = 2)
        val p0 = PlayerState(0, "P0", true, false, null, listOf(Card(Suit.SPADES, Rank.SIX)))
        val p1 = PlayerState(1, "P1", false, true, null, listOf(Card(Suit.SPADES, Rank.SEVEN)))
        var state = GameState(
            rules = rules,
            players = listOf(p0, p1),
            deck = emptyList(),
            trumpCard = null,
            trumpSuit = Suit.DIAMONDS,
            attackerId = 0,
            defenderId = 1,
            activePlayerId = 0,
            defenderInitialHandSize = 1
        )
        state = DurakEngine.applyAction(state, GameAction.Attack(0, Card(Suit.SPADES, Rank.SIX)))
        state = DurakEngine.applyAction(state, GameAction.Defend(1, Card(Suit.SPADES, Rank.SEVEN), 0))

        assertEquals(TurnPhase.GAME_OVER, state.phase)
        assertNotNull(state.gameResult)
        assertTrue(state.gameResult!!.isDraw)
        assertEquals(0, state.gameResult!!.pogonyCount)
    }

    @Test
    fun testPogonySingleSixWin() {
        val rules = GameRules(deckSize = DeckSize.DECK_36, playerCount = 2, allowPogony = true)
        val p0 = PlayerState(0, "You", true, false, null, listOf(Card(Suit.SPADES, Rank.SIX)))
        val p1 = PlayerState(1, "Bot", false, true, null, listOf(Card(Suit.HEARTS, Rank.SEVEN)))
        var state = GameState(
            rules = rules,
            players = listOf(p0, p1),
            deck = emptyList(),
            trumpCard = null,
            trumpSuit = Suit.DIAMONDS,
            attackerId = 0,
            defenderId = 1,
            activePlayerId = 0,
            defenderInitialHandSize = 1
        )
        state = DurakEngine.applyAction(state, GameAction.Attack(0, Card(Suit.SPADES, Rank.SIX)))
        state = DurakEngine.applyAction(state, GameAction.Take(1))

        assertEquals(TurnPhase.GAME_OVER, state.phase)
        assertEquals(1, state.gameResult!!.pogonyCount)
        assertEquals(1, state.gameResult!!.loserId)
        assertTrue(state.lastEvents.any { it.type == GameEventType.GAME_OVER_POGONY_WIN })
    }

    @Test
    fun testPogonyDoubleSixWithTrumpAndThrowInAfterTake() {
        val rules = GameRules(
            deckSize = DeckSize.DECK_36,
            playerCount = 2,
            allowPogony = true,
            allowThrowInAfterTake = true
        )
        val p0 = PlayerState(
            0, "You", true, false, null,
            listOf(Card(Suit.SPADES, Rank.SIX), Card(Suit.DIAMONDS, Rank.SIX)) // 6♦ is trump!
        )
        val p1 = PlayerState(
            1, "Bot", false, true, null,
            listOf(Card(Suit.HEARTS, Rank.SEVEN), Card(Suit.CLUBS, Rank.EIGHT))
        )
        var state = GameState(
            rules = rules,
            players = listOf(p0, p1),
            deck = emptyList(),
            trumpCard = null,
            trumpSuit = Suit.DIAMONDS,
            attackerId = 0,
            defenderId = 1,
            activePlayerId = 0,
            defenderInitialHandSize = 2
        )
        state = DurakEngine.applyAction(state, GameAction.Attack(0, Card(Suit.SPADES, Rank.SIX)))
        state = DurakEngine.applyAction(state, GameAction.Take(1))
        assertEquals(TurnPhase.THROW_IN_AFTER_TAKE, state.phase)
        state = DurakEngine.applyAction(state, GameAction.ThrowIn(0, Card(Suit.DIAMONDS, Rank.SIX)))

        assertEquals(TurnPhase.GAME_OVER, state.phase)
        assertEquals(2, state.gameResult!!.pogonyCount)
        assertTrue(state.lastEvents.any { it.type == GameEventType.GAME_OVER_POGONY_DOUBLE_WIN })
    }

    @Test
    fun testPogonyDeck24UsesNineAndDisabledRuleYieldsZero() {
        val rulesEnabled = GameRules(deckSize = DeckSize.DECK_24, playerCount = 2, allowPogony = true)
        val p0 = PlayerState(0, "You", true, false, null, listOf(Card(Suit.CLUBS, Rank.NINE)))
        val p1 = PlayerState(1, "Bot", false, true, null, listOf(Card(Suit.HEARTS, Rank.TEN)))
        var state = GameState(
            rules = rulesEnabled,
            players = listOf(p0, p1),
            deck = emptyList(),
            trumpCard = null,
            trumpSuit = Suit.SPADES,
            attackerId = 0,
            defenderId = 1,
            activePlayerId = 0,
            defenderInitialHandSize = 1
        )
        state = DurakEngine.applyAction(state, GameAction.Attack(0, Card(Suit.CLUBS, Rank.NINE)))
        state = DurakEngine.applyAction(state, GameAction.Take(1))
        assertEquals(1, state.gameResult!!.pogonyCount)

        // When allowPogony = false -> pogonyCount must be 0
        val rulesDisabled = rulesEnabled.copy(allowPogony = false)
        var state2 = GameState(
            rules = rulesDisabled,
            players = listOf(p0, p1),
            deck = emptyList(),
            trumpCard = null,
            trumpSuit = Suit.SPADES,
            attackerId = 0,
            defenderId = 1,
            activePlayerId = 0,
            defenderInitialHandSize = 1
        )
        state2 = DurakEngine.applyAction(state2, GameAction.Attack(0, Card(Suit.CLUBS, Rank.NINE)))
        state2 = DurakEngine.applyAction(state2, GameAction.Take(1))
        assertEquals(0, state2.gameResult!!.pogonyCount)
        assertTrue(state2.lastEvents.any { it.type == GameEventType.GAME_OVER_WIN })
    }

    @Test
    fun testFullBotGamesAcrossAllModesAndDifficultiesNeverHangOrFail() {
        val configs = listOf(
            GameRules(GameMode.VS_BOTS, GameVariant.PODKIDNOY, false, DeckSize.DECK_24, 2, ThrowInRule.NEIGHBORS_ONLY, true, true, true, BotDifficulty.NOVICE),
            GameRules(GameMode.VS_BOTS, GameVariant.PODKIDNOY, false, DeckSize.DECK_36, 3, ThrowInRule.NEIGHBORS_ONLY, true, true, true, BotDifficulty.EASY),
            GameRules(GameMode.VS_BOTS, GameVariant.PEREVODNOY, true, DeckSize.DECK_36, 4, ThrowInRule.ALL_PLAYERS, true, true, true, BotDifficulty.MEDIUM),
            GameRules(GameMode.VS_BOTS, GameVariant.PEREVODNOY, false, DeckSize.DECK_52, 6, ThrowInRule.NEIGHBORS_ONLY, false, true, true, BotDifficulty.HARD),
            GameRules(GameMode.TEAM_2V2, GameVariant.PODKIDNOY, false, DeckSize.DECK_36, 4, ThrowInRule.ALL_PLAYERS, true, true, true, BotDifficulty.MASTER),
            GameRules(GameMode.TEAM_2V2, GameVariant.PEREVODNOY, true, DeckSize.DECK_36, 4, ThrowInRule.NEIGHBORS_ONLY, true, false, true, BotDifficulty.MASTER)
        )

        for ((idx, rules) in configs.withIndex()) {
            val names = (0 until rules.playerCount).map { "Bot$it" }
            var state = DurakEngine.startNewGame(
                rules = rules,
                playerNames = names,
                humanIndices = emptySet(),
                isTeamMode = rules.mode == GameMode.TEAM_2V2,
                random = Random(1000 + idx)
            )
            var steps = 0
            while (state.phase != TurnPhase.GAME_OVER && steps < 2000) {
                val activeId = state.activePlayerId
                if (state.isTeamMode) {
                    assertNotEquals(
                        "Teammates must never attack each other!",
                        state.getPlayer(state.attackerId).teamId,
                        state.getPlayer(state.defenderId).teamId
                    )
                }
                val action = BotEngine.chooseAction(state, activeId, rules.botDifficulty, Random(steps + idx))
                state = DurakEngine.applyAction(state, action)
                steps++
            }
            assertEquals("Game $idx did not finish within 2000 steps", TurnPhase.GAME_OVER, state.phase)
            assertNotNull("Game $idx missing gameResult", state.gameResult)
        }
    }

    @Test
    fun testSmartHandSortPlayableFirstAndByRankGrouping() {
        val trump = Suit.DIAMONDS
        val hand = listOf(
            Card(Suit.HEARTS, Rank.KING),
            Card(Suit.DIAMONDS, Rank.SEVEN), // trump playable
            Card(Suit.SPADES, Rank.SIX),
            Card(Suit.CLUBS, Rank.NINE),     // non-trump playable
            Card(Suit.HEARTS, Rank.SIX),
            Card(Suit.CLUBS, Rank.SIX)
        )
        val playable = setOf(Card(Suit.DIAMONDS, Rank.SEVEN), Card(Suit.CLUBS, Rank.NINE))

        // Smart sort with playableFirst = true and BY_RANK for rest
        val sorted = DurakEngine.sortHandSmart(hand, trump, HandSortMode.BY_RANK, playable, playableFirst = true)
        assertEquals(6, sorted.size)
        // First: non-trump playable (9♣), second: trump playable (7♦)
        assertEquals(Card(Suit.CLUBS, Rank.NINE), sorted[0])
        assertEquals(Card(Suit.DIAMONDS, Rank.SEVEN), sorted[1])
        // Remaining 4 cards grouped by rank: all three 6s strictly adjacent, then K♥
        assertEquals(Rank.SIX, sorted[2].rank)
        assertEquals(Rank.SIX, sorted[3].rank)
        assertEquals(Rank.SIX, sorted[4].rank)
        assertEquals(Card(Suit.HEARTS, Rank.KING), sorted[5])

        // When playableFirst = false, BY_RANK puts non-trumps by rank first (all three 6s adjacent), then trumps at the right end
        val standard = DurakEngine.sortHandSmart(hand, trump, HandSortMode.BY_RANK, playable, playableFirst = false)
        assertEquals(Rank.SIX, standard[0].rank)
        assertEquals(Rank.SIX, standard[1].rank)
        assertEquals(Rank.SIX, standard[2].rank)
        assertEquals(Card(Suit.CLUBS, Rank.NINE), standard[3])
        assertEquals(Card(Suit.HEARTS, Rank.KING), standard[4])
        assertEquals(Card(Suit.DIAMONDS, Rank.SEVEN), standard[5]) // trump at right end!
    }

    @Test
    fun testImmediateGameOverWhenAttackerExitsWithNonPogonyAndDefenderHasMultipleCards() {
        val rules = GameRules(deckSize = DeckSize.DECK_36, playerCount = 2, allowPogony = true)
        val p0 = PlayerState(0, "You", true, false, null, listOf(Card(Suit.HEARTS, Rank.TEN), Card(Suit.CLUBS, Rank.JACK)))
        val p1 = PlayerState(1, "Bot", false, true, null, listOf(Card(Suit.HEARTS, Rank.NINE))) // last card, not a 6!
        var state = GameState(
            rules = rules,
            players = listOf(p0, p1),
            deck = emptyList(),
            trumpCard = null,
            trumpSuit = Suit.SPADES,
            attackerId = 1,
            defenderId = 0,
            activePlayerId = 1,
            defenderInitialHandSize = 2
        )
        // Bot plays its last card (9♥) while You have 2 cards -> no draw or pogony possible -> immediate game over!
        state = DurakEngine.applyAction(state, GameAction.Attack(1, Card(Suit.HEARTS, Rank.NINE)))
        assertEquals(TurnPhase.GAME_OVER, state.phase)
        assertNotNull(state.gameResult)
        assertEquals(0, state.gameResult!!.loserId)
        assertFalse(state.gameResult!!.isDraw)
    }

    @Test
    fun testNoImmediateGameOverWhenPogonyThreatOrDrawPossible() {
        val rules = GameRules(deckSize = DeckSize.DECK_36, playerCount = 2, allowPogony = true)

        // Case A: Pogony threat (last card is 6♥, defender has 2 cards) -> must allow defense!
        val p0A = PlayerState(0, "You", true, false, null, listOf(Card(Suit.HEARTS, Rank.SEVEN), Card(Suit.CLUBS, Rank.JACK)))
        val p1A = PlayerState(1, "Bot", false, true, null, listOf(Card(Suit.HEARTS, Rank.SIX)))
        var stateA = GameState(
            rules = rules,
            players = listOf(p0A, p1A),
            deck = emptyList(),
            trumpCard = null,
            trumpSuit = Suit.SPADES,
            attackerId = 1,
            defenderId = 0,
            activePlayerId = 1,
            defenderInitialHandSize = 2
        )
        stateA = DurakEngine.applyAction(stateA, GameAction.Attack(1, Card(Suit.HEARTS, Rank.SIX)))
        assertEquals(TurnPhase.DEFENSE, stateA.phase)

        // Case B: Draw possible (defender has 1 card) -> must allow defense!
        val p0B = PlayerState(0, "You", true, false, null, listOf(Card(Suit.HEARTS, Rank.TEN)))
        val p1B = PlayerState(1, "Bot", false, true, null, listOf(Card(Suit.HEARTS, Rank.NINE)))
        var stateB = GameState(
            rules = rules,
            players = listOf(p0B, p1B),
            deck = emptyList(),
            trumpCard = null,
            trumpSuit = Suit.SPADES,
            attackerId = 1,
            defenderId = 0,
            activePlayerId = 1,
            defenderInitialHandSize = 1
        )
        stateB = DurakEngine.applyAction(stateB, GameAction.Attack(1, Card(Suit.HEARTS, Rank.NINE)))
        assertEquals(TurnPhase.DEFENSE, stateB.phase)
    }
}
