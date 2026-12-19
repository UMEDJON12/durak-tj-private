package tj.durak.game.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import tj.durak.game.R
import tj.durak.game.ai.BotEngine
import tj.durak.game.audio.SoundEffect
import tj.durak.game.audio.SoundManager
import tj.durak.game.audio.VoiceOverManager
import tj.durak.game.bluetooth.BluetoothGameManager
import tj.durak.game.bluetooth.BluetoothProtocol
import tj.durak.game.data.*
import tj.durak.game.databinding.ActivityGameBinding
import tj.durak.game.engine.*
import tj.durak.game.util.CardSpeechFormatter
import java.util.ArrayDeque

class GameActivity : BaseActivity(), BluetoothGameManager.Listener {

    private lateinit var binding: ActivityGameBinding
    private lateinit var prefs: PrefsManager
    private lateinit var saveManager: GameSaveManager
    private lateinit var statsManager: StatsManager
    private lateinit var soundManager: SoundManager
    private lateinit var voiceOverManager: VoiceOverManager

    private val handler = Handler(Looper.getMainLooper())
    private val gson = Gson()

    private lateinit var gameState: GameState
    private var localPlayerId: Int = 0
    private var isBluetoothMode: Boolean = false
    private var isBluetoothHost: Boolean = false
    private var statsRecordedForCurrentGame: Boolean = false
    private var gameOverDialog: AlertDialog? = null

    private var selectedCardForConfirm: Card? = null
    private var lastPlayableCardsSnapshot: Set<Card> = emptySet()
    private var pendingBotRunnable: Runnable? = null

    private val speechQueue = ArrayDeque<String>()
    private var isSpeakingQueueRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGameBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        saveManager = GameSaveManager(this)
        statsManager = StatsManager(this)
        soundManager = SoundManager(this)
        voiceOverManager = VoiceOverManager(this) { isScreenReaderActive() }

        initGameState()
        setupListeners()
        applyVisualTheme()
        renderAll(animateNew = false)
        soundManager.play(SoundEffect.DEAL)
        announceNewGameVoice()
        scheduleBotTurnIfNeeded()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                confirmExit()
            }
        })
    }

    private fun announceNewGameVoice() {
        voiceOverManager.enqueueEvent("evt_new_game")
        voiceOverManager.enqueueTrumpSuit(gameState.trumpSuit)
        if (gameState.activePlayerId == localPlayerId && gameState.phase != TurnPhase.GAME_OVER) {
            voiceOverManager.enqueueEvent("evt_your_turn")
        }
    }

    private fun initGameState() {
        val btHostJson = intent.getStringExtra(EXTRA_BT_HOST_INITIAL_STATE)
        val btClientJson = intent.getStringExtra(EXTRA_BT_CLIENT_INITIAL_SNAPSHOT)
        val resumeSaved = intent.getBooleanExtra(EXTRA_RESUME_SAVED, false)

        when {
            btHostJson != null -> {
                isBluetoothMode = true
                isBluetoothHost = true
                localPlayerId = 0
                gameState = gson.fromJson(btHostJson, GameState::class.java)
                BluetoothGameManager.setListener(this)
            }
            btClientJson != null -> {
                isBluetoothMode = true
                isBluetoothHost = false
                val snap = gson.fromJson(btClientJson, BluetoothProtocol.ClientGameSnapshot::class.java)
                localPlayerId = snap.receiverPlayerId
                gameState = BluetoothProtocol.snapshotToLocalGameState(snap)
                BluetoothGameManager.setListener(this)
            }
            resumeSaved -> {
                val loaded = saveManager.loadGame()
                if (loaded != null) {
                    gameState = loaded
                    localPlayerId = 0
                } else {
                    startFreshOfflineGame(prefs.lastRules, prefs.lastRules.isTeam2v2, null)
                }
            }
            else -> {
                val rulesJson = intent.getStringExtra(EXTRA_RULES_JSON)
                val rules = if (rulesJson != null) {
                    runCatching { gson.fromJson(rulesJson, GameRules::class.java) }.getOrDefault(prefs.lastRules)
                } else {
                    prefs.lastRules
                }
                val isTeam2v2 = intent.getBooleanExtra(EXTRA_IS_TEAM_2V2, rules.isTeam2v2)
                startFreshOfflineGame(rules, isTeam2v2, null)
            }
        }
    }

    private fun startFreshOfflineGame(rules: GameRules, isTeam2v2: Boolean, previousLoserId: Int?) {
        val count = if (isTeam2v2) 4 else rules.playerCount
        val names = (0 until count).map { idx ->
            when {
                idx == 0 -> getString(R.string.player_you)
                isTeam2v2 && idx == 2 -> getString(R.string.player_ally)
                else -> getString(R.string.player_bot_format, idx)
            }
        }
        gameState = DurakEngine.startNewGame(
            rules = rules,
            playerNames = names,
            humanIndices = setOf(0),
            isTeamMode = isTeam2v2,
            previousLoserId = previousLoserId
        )
        localPlayerId = 0
        statsRecordedForCurrentGame = false
        saveManager.saveGame(gameState)
    }

    private fun startBluetoothHostRematch(previousLoserId: Int?) {
        val names = gameState.players.map { it.name }
        val humanIds = gameState.players
            .filter { it.isHuman && BluetoothGameManager.isPeerConnected(it.id) }
            .map { it.id }
            .toSet()

        gameState = DurakEngine.startNewGame(
            rules = gameState.rules,
            playerNames = names,
            humanIndices = humanIds,
            isTeamMode = gameState.isTeamMode,
            previousLoserId = previousLoserId
        )
        statsRecordedForCurrentGame = false
        selectedCardForConfirm = null
        BluetoothGameManager.broadcastGameState(gameState)
        renderAll(animateNew = false)
        soundManager.play(SoundEffect.DEAL)
        announceNewGameVoice()
        scheduleBotTurnIfNeeded()
    }

    private fun setupListeners() {
        binding.btnGameMenu.setOnClickListener { confirmExit() }
        binding.btnGameSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnSpeakTable.setOnClickListener {
            val summary = CardSpeechFormatter.buildTableAndTrumpSummary(this, gameState, localPlayerId)
            announceImmediate(summary)
        }
        binding.btnSpeakDeck.setOnClickListener {
            val summary = CardSpeechFormatter.buildDeckAndOpponentsSummary(this, gameState, localPlayerId)
            announceImmediate(summary)
        }

        binding.btnActionPrimary.setOnClickListener {
            if (gameState.activePlayerId != localPlayerId) return@setOnClickListener
            val legal = DurakEngine.getLegalActions(gameState, localPlayerId)
            val takeAction = legal.filterIsInstance<GameAction.Take>().firstOrNull()
            val passAction = legal.filterIsInstance<GameAction.Pass>().firstOrNull()
            when {
                takeAction != null -> submitPlayerAction(takeAction)
                passAction != null -> submitPlayerAction(passAction)
            }
        }

        binding.btnActionConfirm.setOnClickListener {
            val card = selectedCardForConfirm ?: return@setOnClickListener
            selectedCardForConfirm = null
            executeCardTap(card)
        }
    }

    override fun onPause() {
        super.onPause()
        voiceOverManager.pauseAndClear()
    }

    override fun onResume() {
        super.onResume()
        applyVisualTheme()
        renderAll(animateNew = false)
    }

    private fun applyVisualTheme() {
        val hc = prefs.highContrastMode
        val bgRes: Int
        val panelRes: Int
        if (hc) {
            bgRes = R.color.table_hc_bg
            panelRes = R.color.table_hc_panel
        } else {
            when (prefs.tableTheme) {
                TableTheme.GREEN -> {
                    bgRes = R.color.table_green_bg
                    panelRes = R.color.table_green_panel
                }
                TableTheme.BLUE -> {
                    bgRes = R.color.table_blue_bg
                    panelRes = R.color.table_blue_panel
                }
                TableTheme.BURGUNDY -> {
                    bgRes = R.color.table_burgundy_bg
                    panelRes = R.color.table_burgundy_panel
                }
                TableTheme.LIGHT -> {
                    bgRes = R.color.table_light_bg
                    panelRes = R.color.table_light_panel
                }
            }
        }
        binding.rootGameTable.setBackgroundColor(ContextCompat.getColor(this, bgRes))
        binding.topPanel.setBackgroundColor(ContextCompat.getColor(this, panelRes))
        binding.handScroll.setBackgroundColor(ContextCompat.getColor(this, panelRes))

        val isLight = !hc && prefs.tableTheme == TableTheme.LIGHT
        val textColor = if (isLight) Color.parseColor("#111111") else Color.WHITE
        val subColor = if (isLight) Color.parseColor("#37474F") else Color.parseColor("#D0E8DC")
        val trumpColor = if (isLight) Color.parseColor("#B71C1C") else Color.parseColor("#FFD54F")

        binding.tvTurnStatus.setTextColor(textColor)
        binding.btnGameMenu.setTextColor(textColor)
        binding.btnGameSettings.setTextColor(textColor)
        binding.tvDeckInfo.setTextColor(textColor)
        binding.tvDiscardInfo.setTextColor(subColor)
        binding.tvTrumpInfo.setTextColor(trumpColor)

        val fontScale = prefs.cardSize.scale
        binding.tvTurnStatus.textSize = 15f * fontScale
        binding.tvDeckInfo.textSize = 14f * fontScale
        binding.tvTrumpInfo.textSize = 16f * fontScale
        binding.tvDiscardInfo.textSize = 14f * fontScale
    }

    private fun renderAll(animateNew: Boolean) {
        renderStatusAndDeck()
        renderOpponents()
        renderTable(animateNew)
        renderActionButtons()
        renderLocalHand()
    }

    private fun resolveResultTitle(state: GameState): String {
        val res = state.gameResult ?: return ""
        if (res.isDraw) return getString(R.string.result_draw_title)
        val localWon = isLocalPlayerWinner(state)
        return when {
            res.pogonyCount >= 2 && localWon -> getString(R.string.result_pogony_double_win_title)
            res.pogonyCount == 1 && localWon -> getString(R.string.result_pogony_win_title)
            res.pogonyCount >= 1 && !localWon -> getString(R.string.result_pogony_lose_title)
            localWon -> getString(R.string.result_win_title)
            else -> getString(R.string.result_lose_title)
        }
    }

    private fun renderStatusAndDeck() {
        val state = gameState
        val active = state.getPlayer(state.activePlayerId)
        binding.tvTurnStatus.text = when {
            state.phase == TurnPhase.GAME_OVER -> resolveResultTitle(state)
            active.id == localPlayerId -> when (state.phase) {
                TurnPhase.ATTACK -> if (state.table.isEmpty()) {
                    getString(R.string.status_your_attack)
                } else {
                    getString(R.string.status_your_throw_in)
                }
                TurnPhase.DEFENSE -> getString(R.string.status_your_defense)
                TurnPhase.THROW_IN_AFTER_TAKE -> getString(R.string.status_your_throw_in)
                TurnPhase.GAME_OVER -> ""
            }
            else -> getString(R.string.status_waiting_player, active.name)
        }

        binding.tvDeckInfo.text = getString(R.string.label_deck_short, state.deck.size)
        val trumpSym = state.trumpSuit.symbol
        val trumpLabel = if (state.trumpCard != null) {
            "$trumpSym ${state.trumpCard.rank.shortLabel}"
        } else {
            "$trumpSym (${CardSpeechFormatter.suitNominative(this, state.trumpSuit)})"
        }
        binding.tvTrumpInfo.text = getString(R.string.label_trump_short, trumpLabel)
        binding.tvDiscardInfo.text = getString(R.string.label_discard_short, state.discardPile.size)
    }

    private fun renderOpponents() {
        binding.opponentsContainer.removeAllViews()
        val state = gameState
        val localTeam = state.getPlayer(localPlayerId).teamId
        val density = resources.displayMetrics.density
        val hc = prefs.highContrastMode

        for (p in state.players) {
            if (p.id == localPlayerId) continue
            val isTurn = p.id == state.activePlayerId && state.phase != TurnPhase.GAME_OVER
            val isAlly = state.isTeamMode && localTeam != null && p.teamId == localTeam

            val roleTag = when {
                p.isOut -> getString(R.string.label_player_out)
                p.id == state.defenderId -> getString(R.string.label_role_defend)
                p.id == state.attackerId -> getString(R.string.label_role_attack)
                else -> ""
            }

            val chip = TextView(this).apply {
                val cardsStr = if (p.isOut) getString(R.string.label_player_out) else getString(R.string.label_cards_short, p.hand.size)
                val teamPrefix = if (isAlly) "[★] " else ""
                val roleSuffix = if (roleTag.isNotEmpty() && !p.isOut) " • $roleTag" else ""
                text = "$teamPrefix${p.name}: $cardsStr$roleSuffix"
                textSize = 13f * prefs.cardSize.scale
                setTextColor(Color.WHITE)
                setPadding((12 * density).toInt(), (8 * density).toInt(), (12 * density).toInt(), (8 * density).toInt())
                minHeight = (44 * density).toInt()
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true

                val bg = GradientDrawable().apply {
                    cornerRadius = 10f * density
                    setColor(
                        when {
                            isTurn -> if (hc) Color.parseColor("#FF6F00") else Color.parseColor("#2E7D32")
                            isAlly -> Color.parseColor("#1565C0")
                            else -> Color.parseColor("#263238")
                        }
                    )
                    if (isTurn || hc) {
                        setStroke((2 * density).toInt(), if (isTurn) Color.YELLOW else Color.WHITE)
                    }
                }
                background = bg
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (8 * density).toInt() }
            }
            binding.opponentsContainer.addView(chip)
        }
    }

    private fun renderTable(animateNew: Boolean) {
        binding.tableContainer.removeAllViews()
        val state = gameState
        val density = resources.displayMetrics.density
        val scale = prefs.cardSize.scale
        val cardW = (74 * scale * density).toInt()
        val cardH = (106 * scale * density).toInt()

        if (state.table.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = getString(R.string.announce_table_empty)
                textSize = 16f * scale
                setTextColor(
                    if (!prefs.highContrastMode && prefs.tableTheme == TableTheme.LIGHT) Color.DKGRAY
                    else Color.parseColor("#A5D6A7")
                )
                isFocusable = true
            }
            binding.tableContainer.addView(emptyTv)
            return
        }

        val animDur = (220f * prefs.animationSpeed.durationMultiplier).toLong()

        state.table.forEachIndexed { index, slot ->
            val slotFrame = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    cardW + (18 * density).toInt(),
                    cardH + (26 * density).toInt()
                ).apply { marginEnd = (10 * density).toInt() }
            }

            val atkView = PlayingCardView(this).apply {
                card = slot.attackCard
                isTrumpCard = slot.attackCard.suit == state.trumpSuit
                highContrast = prefs.highContrastMode
                fourColorDeck = prefs.fourColorDeck
                layoutParams = FrameLayout.LayoutParams(cardW, cardH, Gravity.TOP or Gravity.START)
                contentDescription = if (slot.isDefended) {
                    getString(
                        R.string.announce_defended_pair,
                        CardSpeechFormatter.formatCard(this@GameActivity, slot.attackCard, state.trumpSuit),
                        CardSpeechFormatter.formatCard(this@GameActivity, slot.defenseCard!!, state.trumpSuit)
                    )
                } else {
                    CardSpeechFormatter.formatCard(this@GameActivity, slot.attackCard, state.trumpSuit)
                }
                isFocusable = true
            }
            slotFrame.addView(atkView)

            if (slot.defenseCard != null) {
                val defView = PlayingCardView(this).apply {
                    card = slot.defenseCard
                    isTrumpCard = slot.defenseCard.suit == state.trumpSuit
                    highContrast = prefs.highContrastMode
                    fourColorDeck = prefs.fourColorDeck
                    layoutParams = FrameLayout.LayoutParams(cardW, cardH, Gravity.TOP or Gravity.START).apply {
                        leftMargin = (14 * density).toInt()
                        topMargin = (20 * density).toInt()
                    }
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                slotFrame.addView(defView)
            }

            if (animateNew && index == state.table.lastIndex && animDur > 0L) {
                slotFrame.alpha = 0f
                slotFrame.scaleX = 0.85f
                slotFrame.scaleY = 0.85f
                slotFrame.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(animDur).start()
            }

            binding.tableContainer.addView(slotFrame)
        }
    }

    private fun renderActionButtons() {
        val state = gameState
        if (state.phase == TurnPhase.GAME_OVER || state.activePlayerId != localPlayerId) {
            binding.btnActionPrimary.visibility = View.GONE
            binding.btnActionConfirm.visibility = View.GONE
            return
        }

        val legal = DurakEngine.getLegalActions(state, localPlayerId)
        val canTake = legal.any { it is GameAction.Take }
        val canPass = legal.any { it is GameAction.Pass }

        when {
            canTake -> {
                binding.btnActionPrimary.visibility = View.VISIBLE
                binding.btnActionPrimary.setText(R.string.btn_take)
                binding.btnActionPrimary.setBackgroundColor(ContextCompat.getColor(this, R.color.btn_take))
            }
            canPass -> {
                binding.btnActionPrimary.visibility = View.VISIBLE
                val label = if (state.defenderTaking) R.string.btn_pass else R.string.btn_bito
                binding.btnActionPrimary.setText(label)
                binding.btnActionPrimary.setBackgroundColor(ContextCompat.getColor(this, R.color.btn_bito))
            }
            else -> {
                binding.btnActionPrimary.visibility = View.GONE
            }
        }

        if (prefs.confirmMove && selectedCardForConfirm != null) {
            binding.btnActionConfirm.visibility = View.VISIBLE
        } else {
            binding.btnActionConfirm.visibility = View.GONE
        }
    }

    private fun renderLocalHand() {
        binding.handContainer.removeAllViews()
        val state = gameState
        val localPlayer = state.getPlayer(localPlayerId)
        val isMyTurn = state.activePlayerId == localPlayerId && state.phase != TurnPhase.GAME_OVER
        val playableCards = if (isMyTurn) DurakEngine.getPlayableCardsForPlayer(state, localPlayerId) else emptySet()
        val sortedHand = DurakEngine.sortHandSmart(
            hand = localPlayer.hand,
            trumpSuit = state.trumpSuit,
            sortMode = prefs.handSortMode,
            playableCards = playableCards,
            playableFirst = isMyTurn && prefs.playableCardsFirst
        )

        val density = resources.displayMetrics.density
        val scale = prefs.cardSize.scale
        val cardW = (76 * scale * density).toInt()
        val cardH = (110 * scale * density).toInt()
        val gap = if (prefs.cardSize == CardSizeOption.NORMAL && !isScreenReaderActive() && sortedHand.size > 6) {
            (4 * density).toInt()
        } else {
            (8 * density).toInt()
        }

        for (card in sortedHand) {
            val playable = card in playableCards
            val selected = card == selectedCardForConfirm
            val cardView = PlayingCardView(this).apply {
                this.card = card
                isTrumpCard = card.suit == state.trumpSuit
                isPlayable = playable
                isSelectedForConfirm = selected
                dimWhenUnplayable = isMyTurn
                highContrast = prefs.highContrastMode
                fourColorDeck = prefs.fourColorDeck
                isClickable = true
                isFocusable = true
                contentDescription = CardSpeechFormatter.formatHandCardDescription(
                    this@GameActivity, card, state, localPlayerId
                )
                layoutParams = LinearLayout.LayoutParams(cardW, cardH).apply {
                    marginEnd = gap
                    bottomMargin = if (selected) (14 * density).toInt() else if (playable) (6 * density).toInt() else 0
                }
                setOnClickListener { onHandCardClicked(card) }
            }
            binding.handContainer.addView(cardView)
        }

        if (isMyTurn && playableCards.isNotEmpty() && playableCards != lastPlayableCardsSnapshot) {
            binding.handScroll.post { binding.handScroll.scrollTo(0, 0) }
        }
        lastPlayableCardsSnapshot = if (isMyTurn) playableCards else emptySet()
    }

    private fun onHandCardClicked(card: Card) {
        if (gameState.phase == TurnPhase.GAME_OVER || gameState.activePlayerId != localPlayerId) return
        val targets = DurakEngine.getLegalTargetsForCard(gameState, localPlayerId, card)
        if (targets.isEmpty()) {
            soundManager.vibrateLight()
            return
        }

        if (prefs.confirmMove) {
            if (selectedCardForConfirm == card) {
                selectedCardForConfirm = null
                executeCardTap(card)
            } else {
                selectedCardForConfirm = card
                soundManager.vibrateLight()
                renderActionButtons()
                renderLocalHand()
                announceImmediate(
                    getString(
                        R.string.dialog_confirm_card,
                        CardSpeechFormatter.formatCard(this, card, gameState.trumpSuit)
                    )
                )
            }
        } else {
            executeCardTap(card)
        }
    }

    private fun executeCardTap(card: Card) {
        val actions = DurakEngine.getLegalTargetsForCard(gameState, localPlayerId, card)
        if (actions.isEmpty()) return

        if (actions.size == 1) {
            submitPlayerAction(actions.first())
            return
        }

        val labels = actions.map { act ->
            when (act) {
                is GameAction.Defend -> {
                    val target = gameState.table[act.slotIndex].attackCard
                    getString(R.string.action_beat_card, CardSpeechFormatter.formatCard(this, target, gameState.trumpSuit))
                }
                is GameAction.Transfer -> getString(R.string.action_transfer_with_card)
                is GameAction.Proezdnoy -> getString(R.string.action_proezdnoy_with_card)
                else -> act.toString()
            }
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(
                getString(
                    R.string.dialog_choose_action_title,
                    CardSpeechFormatter.formatCard(this, card, gameState.trumpSuit)
                )
            )
            .setItems(labels) { _, which ->
                submitPlayerAction(actions[which])
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun submitPlayerAction(action: GameAction) {
        selectedCardForConfirm = null
        if (isBluetoothMode && !isBluetoothHost) {
            BluetoothGameManager.sendClientAction(action)
            soundManager.vibrateLight()
            return
        }
        applyAndBroadcast(action)
    }

    private fun applyAndBroadcast(action: GameAction) {
        val prevActive = gameState.activePlayerId
        gameState = runCatching { DurakEngine.applyAction(gameState, action) }.getOrElse { return }

        if (!isBluetoothMode) {
            saveManager.saveGame(gameState)
        } else if (isBluetoothHost) {
            BluetoothGameManager.broadcastGameState(gameState)
        }

        handleEventsAudioAndSpeech(gameState.lastEvents, prevActive)
        renderAll(animateNew = true)

        if (gameState.phase == TurnPhase.GAME_OVER) {
            handleGameOver()
        } else {
            scheduleBotTurnIfNeeded()
        }
    }

    private fun scheduleBotTurnIfNeeded() {
        pendingBotRunnable?.let { handler.removeCallbacks(it) }
        pendingBotRunnable = null

        if (gameState.phase == TurnPhase.GAME_OVER) return
        if (isBluetoothMode && !isBluetoothHost) return

        val activePlayer = gameState.getPlayer(gameState.activePlayerId)
        if (!activePlayer.isBot) return

        val delay = if (isScreenReaderActive()) {
            prefs.botSpeed.accessibleDelayMs
        } else {
            prefs.botSpeed.delayMs
        }

        val runnable = Runnable {
            if (isFinishing || gameState.phase == TurnPhase.GAME_OVER) return@Runnable
            val currentActive = gameState.getPlayer(gameState.activePlayerId)
            if (!currentActive.isBot) return@Runnable
            val botAction = BotEngine.chooseAction(gameState, currentActive.id, gameState.rules.botDifficulty)
            applyAndBroadcast(botAction)
        }
        pendingBotRunnable = runnable
        handler.postDelayed(runnable, delay)
    }

    private fun handleEventsAudioAndSpeech(events: List<GameEvent>, prevActive: Int) {
        val detailed = prefs.speechVerbosity == SpeechVerbosity.DETAILED
        val speechPhrases = mutableListOf<String>()

        for (ev in events) {
            when (ev.type) {
                GameEventType.CARD_ATTACKED, GameEventType.CARD_THROWN_IN -> {
                    soundManager.play(SoundEffect.PLAY_CARD)
                    soundManager.vibrateLight()
                    ev.card?.let { voiceOverManager.enqueueCard(it) }
                }
                GameEventType.CARD_DEFENDED -> {
                    soundManager.play(SoundEffect.DEFEND_CARD)
                    soundManager.vibrateLight()
                    ev.card?.let { voiceOverManager.enqueueCard(it) }
                }
                GameEventType.TRANSFERRED -> {
                    soundManager.play(SoundEffect.TRANSFER)
                    soundManager.vibrateMedium()
                    voiceOverManager.enqueueEvent("evt_transfer")
                    ev.card?.let { voiceOverManager.enqueueCard(it) }
                }
                GameEventType.PROEZDNOY_USED -> {
                    soundManager.play(SoundEffect.TRANSFER)
                    soundManager.vibrateMedium()
                    voiceOverManager.enqueueEvent("evt_proezdnoy")
                    ev.card?.let { voiceOverManager.enqueueCard(it) }
                }
                GameEventType.DEFENDER_DECLARED_TAKE -> {
                    voiceOverManager.enqueueEvent("evt_take")
                }
                GameEventType.DEFENDER_TOOK_CARDS -> {
                    soundManager.play(SoundEffect.TAKE)
                    soundManager.vibrateMedium()
                }
                GameEventType.ROUND_BITO -> {
                    soundManager.play(SoundEffect.BITO)
                    voiceOverManager.enqueueEvent("evt_bito")
                }
                GameEventType.PLAYER_PASSED -> {
                    voiceOverManager.enqueueEvent("evt_pass")
                }
                GameEventType.PLAYER_OUT -> {
                    voiceOverManager.enqueueEvent("evt_player_out")
                }
                GameEventType.GAME_OVER_WIN,
                GameEventType.GAME_OVER_LOSE,
                GameEventType.GAME_OVER_DRAW,
                GameEventType.GAME_OVER_POGONY_WIN,
                GameEventType.GAME_OVER_POGONY_DOUBLE_WIN,
                GameEventType.GAME_OVER_POGONY_LOSE -> {
                    playGameOverAudioAndVoice()
                }
                GameEventType.GAME_STARTED -> Unit
            }

            // Use local-player perspective for game over screen reader text
            val text = when (ev.type) {
                GameEventType.GAME_OVER_WIN,
                GameEventType.GAME_OVER_LOSE,
                GameEventType.GAME_OVER_DRAW,
                GameEventType.GAME_OVER_POGONY_WIN,
                GameEventType.GAME_OVER_POGONY_DOUBLE_WIN,
                GameEventType.GAME_OVER_POGONY_LOSE -> resolveResultTitle(gameState)
                else -> CardSpeechFormatter.formatEvent(this, ev, gameState, detailed)
            }
            if (!text.isNullOrBlank()) {
                speechPhrases.add(text)
            }
        }

        if (gameState.phase != TurnPhase.GAME_OVER &&
            gameState.activePlayerId == localPlayerId &&
            prevActive != localPlayerId
        ) {
            soundManager.play(SoundEffect.YOUR_TURN)
            voiceOverManager.enqueueEvent("evt_your_turn")
            speechPhrases.add(getString(R.string.announce_your_turn))
        }

        if (speechPhrases.isNotEmpty()) {
            enqueueSpeech(speechPhrases.joinToString(". "))
        }
    }

    private fun playGameOverAudioAndVoice() {
        val res = gameState.gameResult ?: return
        if (res.isDraw) {
            soundManager.play(SoundEffect.DRAW)
            voiceOverManager.enqueueEvent("evt_draw")
            return
        }
        val localWon = isLocalPlayerWinner(gameState)
        soundManager.play(if (localWon) SoundEffect.WIN else SoundEffect.LOSE)
        val voiceKey = when {
            res.pogonyCount >= 2 && localWon -> "evt_pogony_double_win"
            res.pogonyCount == 1 && localWon -> "evt_pogony_win"
            res.pogonyCount >= 1 && !localWon -> "evt_pogony_lose"
            gameState.isTeamMode && localWon -> "evt_team_win"
            gameState.isTeamMode && !localWon -> "evt_team_lose"
            localWon -> "evt_win"
            else -> "evt_lose"
        }
        voiceOverManager.enqueueEvent(voiceKey)
    }

    private fun enqueueSpeech(text: String) {
        if (!isScreenReaderActive()) return
        speechQueue.addLast(text)
        if (!isSpeakingQueueRunning) {
            drainSpeechQueue()
        }
    }

    private fun drainSpeechQueue() {
        val next = speechQueue.pollFirst()
        if (next == null) {
            isSpeakingQueueRunning = false
            return
        }
        isSpeakingQueueRunning = true
        binding.rootGameTable.announceForAccessibility(next)
        val dynamicDelayMs = 1100L + (next.length * 38L).coerceAtMost(2600L)
        handler.postDelayed({ drainSpeechQueue() }, dynamicDelayMs)
    }

    private fun announceImmediate(text: String) {
        speechQueue.clear()
        isSpeakingQueueRunning = false
        binding.rootGameTable.announceForAccessibility(text)
    }

    private fun isLocalPlayerWinner(state: GameState): Boolean {
        val res = state.gameResult ?: return false
        if (res.isDraw) return false
        return if (state.isTeamMode) {
            state.getPlayer(localPlayerId).teamId == res.winningTeamId
        } else {
            res.loserId != localPlayerId
        }
    }

    private fun handleGameOver() {
        val res = gameState.gameResult ?: return
        if (!statsRecordedForCurrentGame) {
            statsRecordedForCurrentGame = true
            val outcome = when {
                res.isDraw -> MatchOutcome.DRAW
                isLocalPlayerWinner(gameState) -> MatchOutcome.WIN
                else -> MatchOutcome.LOSS
            }
            val mode = when {
                isBluetoothMode -> GameMode.BLUETOOTH
                gameState.isTeamMode -> GameMode.TEAM_2V2
                else -> GameMode.VS_BOTS
            }
            statsManager.recordMatch(mode, gameState.rules.botDifficulty, outcome, res.pogonyCount)
            if (!isBluetoothMode) saveManager.clearSave()
        }

        val title = resolveResultTitle(gameState)
        val msg = when {
            res.isDraw -> getString(R.string.result_draw_title)
            gameState.isTeamMode -> if (isLocalPlayerWinner(gameState)) {
                getString(R.string.result_team_win)
            } else {
                getString(R.string.result_team_lose)
            }
            res.loserId != null -> getString(R.string.result_loser_name, gameState.getPlayer(res.loserId).name)
            else -> ""
        }

        gameOverDialog?.dismiss()
        val builder = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg)
            .setCancelable(false)
            .setNegativeButton(R.string.btn_main_menu) { _, _ ->
                if (isBluetoothMode) BluetoothGameManager.stopAll()
                finish()
            }

        if (!isBluetoothMode) {
            builder.setPositiveButton(R.string.btn_play_again) { _, _ ->
                startFreshOfflineGame(gameState.rules, gameState.isTeamMode, res.loserId)
                renderAll(animateNew = false)
                soundManager.play(SoundEffect.DEAL)
                announceNewGameVoice()
                scheduleBotTurnIfNeeded()
            }
        } else if (isBluetoothHost) {
            builder.setPositiveButton(R.string.btn_play_again) { _, _ ->
                startBluetoothHostRematch(res.loserId)
            }
        }
        gameOverDialog = builder.show()
    }

    private fun confirmExit() {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_exit_game_title)
            .setMessage(if (isBluetoothMode) R.string.dialog_exit_bt_msg else R.string.dialog_exit_game_msg)
            .setPositiveButton(R.string.btn_leave) { _, _ ->
                if (isBluetoothMode) BluetoothGameManager.stopAll()
                finish()
            }
            .setNegativeButton(R.string.btn_stay, null)
            .show()
    }

    // Bluetooth callbacks
    override fun onGameSnapshotReceived(snapshot: BluetoothProtocol.ClientGameSnapshot) {
        val wasGameOver = gameState.phase == TurnPhase.GAME_OVER
        val prevActive = gameState.activePlayerId
        localPlayerId = snapshot.receiverPlayerId
        gameState = BluetoothProtocol.snapshotToLocalGameState(snapshot)

        // Detect Host rematch over same Bluetooth connection
        if (wasGameOver && gameState.phase != TurnPhase.GAME_OVER) {
            gameOverDialog?.dismiss()
            gameOverDialog = null
            statsRecordedForCurrentGame = false
            selectedCardForConfirm = null
            soundManager.play(SoundEffect.DEAL)
            announceNewGameVoice()
            renderAll(animateNew = false)
            return
        }

        handleEventsAudioAndSpeech(gameState.lastEvents, prevActive)
        renderAll(animateNew = true)
        if (gameState.phase == TurnPhase.GAME_OVER) {
            handleGameOver()
        }
    }

    override fun onClientActionReceived(action: GameAction) {
        if (!isBluetoothHost) return
        applyAndBroadcast(action)
    }

    override fun onPeerDisconnected(playerId: Int, playerName: String) {
        if (!isBluetoothHost) {
            announceImmediate(getString(R.string.bt_player_replaced_by_bot, playerName))
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.bt_peer_disconnected_title)
            .setMessage(getString(R.string.bt_peer_disconnected_msg, playerName))
            .setPositiveButton(R.string.bt_replace_with_bot) { _, _ ->
                val updatedPlayers = gameState.players.map { p ->
                    if (p.id == playerId) p.copy(isHuman = false, isBot = true, isDisconnected = true) else p
                }
                gameState = gameState.copy(players = updatedPlayers)
                BluetoothGameManager.broadcastDisconnectNotice(playerId, playerName, true)
                BluetoothGameManager.broadcastGameState(gameState)
                renderAll(animateNew = false)
                scheduleBotTurnIfNeeded()
            }
            .setNegativeButton(R.string.bt_end_match) { _, _ ->
                BluetoothGameManager.stopAll()
                finish()
            }
            .setCancelable(false)
            .show()
    }

    override fun onHostDisconnected() {
        AlertDialog.Builder(this)
            .setTitle(R.string.bt_peer_disconnected_title)
            .setMessage(R.string.bt_host_disconnected)
            .setPositiveButton(R.string.btn_ok) { _, _ ->
                BluetoothGameManager.stopAll()
                finish()
            }
            .setCancelable(false)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        gameOverDialog?.dismiss()
        pendingBotRunnable?.let { handler.removeCallbacks(it) }
        handler.removeCallbacksAndMessages(null)
        soundManager.release()
        voiceOverManager.release()
    }

    companion object {
        const val EXTRA_RULES_JSON = "extra_rules_json"
        const val EXTRA_IS_TEAM_2V2 = "extra_is_team_2v2"
        const val EXTRA_RESUME_SAVED = "extra_resume_saved"
        const val EXTRA_BT_HOST_INITIAL_STATE = "extra_bt_host_state"
        const val EXTRA_BT_CLIENT_INITIAL_SNAPSHOT = "extra_bt_client_snapshot"
    }
}
