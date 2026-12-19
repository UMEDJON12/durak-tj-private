package tj.durak.game.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.os.Handler
import android.os.Looper
import tj.durak.game.engine.GameAction
import tj.durak.game.engine.GameRules
import tj.durak.game.engine.GameState
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Singleton manager that persists active Bluetooth RFCOMM connections across Lobby -> GameActivity.
 * Outbound messages use a dedicated single-threaded executor to guarantee strict FIFO packet order.
 */
object BluetoothGameManager {

    enum class Role { NONE, HOST, CLIENT }

    interface Listener {
        fun onLobbyUpdated(playerNames: List<String>, rules: GameRules, isTeamMode: Boolean, localPlayerId: Int) {}
        fun onGameSnapshotReceived(snapshot: BluetoothProtocol.ClientGameSnapshot) {}
        fun onClientActionReceived(action: GameAction) {}
        fun onPeerDisconnected(playerId: Int, playerName: String) {}
        fun onHostDisconnected() {}
        fun onConnectionError(message: String) {}
        fun onConnectedToHost() {}
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val readerExecutor = Executors.newCachedThreadPool()
    private val sendExecutor = Executors.newSingleThreadExecutor()
    private val uuid: UUID = UUID.fromString(BluetoothProtocol.SERVICE_UUID)

    @Volatile
    var role: Role = Role.NONE
        private set

    @Volatile
    var localPlayerId: Int = 0
        private set

    @Volatile
    var currentRules: GameRules = GameRules()
        private set

    @Volatile
    var currentIsTeamMode: Boolean = false
        private set

    private var listener: Listener? = null
    private var serverSocket: BluetoothServerSocket? = null
    private var clientSocket: BluetoothSocket? = null
    private var clientWriter: BufferedWriter? = null

    private data class PeerConnection(
        val playerId: Int,
        var playerName: String,
        val socket: BluetoothSocket,
        val writer: BufferedWriter
    )

    private val hostPeers = ConcurrentHashMap<Int, PeerConnection>()
    private val hostPlayerNames = ConcurrentHashMap<Int, String>()
    @Volatile
    private var hostAccepting = false

    fun setListener(l: Listener?) {
        listener = l
    }

    @SuppressLint("MissingPermission")
    fun startHost(
        adapter: BluetoothAdapter,
        hostName: String,
        rules: GameRules,
        isTeamMode: Boolean
    ) {
        stopAll()
        role = Role.HOST
        localPlayerId = 0
        currentRules = rules
        currentIsTeamMode = isTeamMode
        hostPlayerNames[0] = hostName
        hostAccepting = true

        readerExecutor.execute {
            try {
                val server = adapter.listenUsingRfcommWithServiceRecord(BluetoothProtocol.SERVICE_NAME, uuid)
                serverSocket = server
                notifyLobby()

                var nextId = 1
                // Dynamically check currentRules.playerCount so changing seat count in lobby works cleanly
                while (hostAccepting && nextId < 6) {
                    if (nextId >= currentRules.playerCount) {
                        Thread.sleep(250L)
                        continue
                    }
                    val socket = server.accept() // blocking
                    if (!hostAccepting) {
                        runCatching { socket.close() }
                        break
                    }
                    if (nextId >= currentRules.playerCount) {
                        runCatching { socket.close() }
                        continue
                    }
                    val assignedId = nextId++
                    val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
                    val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
                    val defaultName = socket.remoteDevice?.name ?: "Player ${assignedId + 1}"
                    val peer = PeerConnection(assignedId, defaultName, socket, writer)
                    hostPeers[assignedId] = peer
                    hostPlayerNames[assignedId] = defaultName
                    notifyLobby()
                    sendLobbyToAllPeers()
                    listenToPeer(peer, reader)
                }
            } catch (e: Exception) {
                if (hostAccepting) {
                    post { listener?.onConnectionError(e.localizedMessage ?: "Bluetooth host error") }
                }
            }
        }
    }

    fun updateHostRules(rules: GameRules, isTeamMode: Boolean) {
        if (role != Role.HOST) return
        currentRules = rules
        currentIsTeamMode = isTeamMode
        notifyLobby()
        sendLobbyToAllPeers()
    }

    fun getConnectedPlayerNames(): List<String> {
        return (0 until currentRules.playerCount).mapNotNull { hostPlayerNames[it] }
    }

    fun getConnectedHumanIds(): Set<Int> {
        return (setOf(0) + hostPeers.keys).toSet()
    }

    fun isPeerConnected(playerId: Int): Boolean = playerId == 0 || hostPeers.containsKey(playerId)

    private fun listenToPeer(peer: PeerConnection, reader: BufferedReader) {
        readerExecutor.execute {
            try {
                while (true) {
                    val line = reader.readLine() ?: break
                    val env = BluetoothProtocol.decode(line) ?: continue
                    when (env.type) {
                        "HELLO" -> {
                            val hello = BluetoothProtocol.decodePayload(env, BluetoothProtocol.HelloPayload::class.java)
                            if (hello != null && hello.playerName.isNotBlank()) {
                                peer.playerName = hello.playerName
                                hostPlayerNames[peer.playerId] = hello.playerName
                                notifyLobby()
                                sendLobbyToAllPeers()
                            }
                        }
                        "ACTION" -> {
                            val payload = BluetoothProtocol.decodePayload(env, BluetoothProtocol.ClientActionPayload::class.java)
                            val action = payload?.let { BluetoothProtocol.payloadToAction(it) }
                            if (action != null && action.playerId == peer.playerId) {
                                post { listener?.onClientActionReceived(action) }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Disconnected
            } finally {
                hostPeers.remove(peer.playerId)
                runCatching { peer.socket.close() }
                post { listener?.onPeerDisconnected(peer.playerId, peer.playerName) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToHost(device: BluetoothDevice, localName: String) {
        stopAll()
        role = Role.CLIENT
        readerExecutor.execute {
            try {
                val socket = device.createRfcommSocketToServiceRecord(uuid)
                socket.connect()
                clientSocket = socket
                val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
                val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
                clientWriter = writer

                sendExecutor.execute {
                    runCatching {
                        writeLine(writer, BluetoothProtocol.encode("HELLO", BluetoothProtocol.HelloPayload(localName)))
                    }
                }
                post { listener?.onConnectedToHost() }

                while (true) {
                    val line = reader.readLine() ?: break
                    val env = BluetoothProtocol.decode(line) ?: continue
                    when (env.type) {
                        "LOBBY" -> {
                            val lobby = BluetoothProtocol.decodePayload(env, BluetoothProtocol.LobbyStatePayload::class.java)
                            if (lobby != null) {
                                localPlayerId = lobby.assignedPlayerId
                                currentRules = lobby.rules
                                currentIsTeamMode = lobby.isTeamMode
                                post {
                                    listener?.onLobbyUpdated(
                                        lobby.playerNames,
                                        lobby.rules,
                                        lobby.isTeamMode,
                                        lobby.assignedPlayerId
                                    )
                                }
                            }
                        }
                        "SNAPSHOT" -> {
                            val snap = BluetoothProtocol.decodePayload(env, BluetoothProtocol.ClientGameSnapshot::class.java)
                            if (snap != null) {
                                localPlayerId = snap.receiverPlayerId
                                post { listener?.onGameSnapshotReceived(snap) }
                            }
                        }
                        "DISCONNECT_NOTICE" -> {
                            val notice = BluetoothProtocol.decodePayload(env, BluetoothProtocol.DisconnectNoticePayload::class.java)
                            if (notice != null) {
                                post { listener?.onPeerDisconnected(notice.playerId, notice.playerName) }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                if (role == Role.CLIENT) {
                    post { listener?.onHostDisconnected() }
                }
            }
        }
    }

    fun broadcastGameState(state: GameState) {
        if (role != Role.HOST) return
        if (hostAccepting) {
            hostAccepting = false
            runCatching { serverSocket?.close() }
        }
        val peersSnapshot = hostPeers.entries.toList()
        val encodedPerPeer = peersSnapshot.map { (peerId, peer) ->
            peer to BluetoothProtocol.encode("SNAPSHOT", BluetoothProtocol.toPersonalizedSnapshot(state, peerId))
        }
        sendExecutor.execute {
            for ((peer, msg) in encodedPerPeer) {
                runCatching { writeLine(peer.writer, msg) }
            }
        }
    }

    fun broadcastDisconnectNotice(playerId: Int, playerName: String, replacedByBot: Boolean) {
        if (role != Role.HOST) return
        val msg = BluetoothProtocol.encode(
            "DISCONNECT_NOTICE",
            BluetoothProtocol.DisconnectNoticePayload(playerId, playerName, replacedByBot)
        )
        val peersSnapshot = hostPeers.values.toList()
        sendExecutor.execute {
            for (peer in peersSnapshot) {
                runCatching { writeLine(peer.writer, msg) }
            }
        }
    }

    fun sendClientAction(action: GameAction) {
        if (role != Role.CLIENT) return
        val writer = clientWriter ?: return
        val msg = BluetoothProtocol.encode("ACTION", BluetoothProtocol.actionToPayload(action))
        sendExecutor.execute {
            runCatching { writeLine(writer, msg) }
        }
    }

    private fun sendLobbyToAllPeers() {
        val names = getConnectedPlayerNames()
        val rules = currentRules
        val isTeam = currentIsTeamMode
        val peersSnapshot = hostPeers.entries.toList()
        sendExecutor.execute {
            for ((peerId, peer) in peersSnapshot) {
                val payload = BluetoothProtocol.LobbyStatePayload(
                    rules = rules,
                    isTeamMode = isTeam,
                    playerNames = names,
                    assignedPlayerId = peerId,
                    totalSeats = rules.playerCount
                )
                val msg = BluetoothProtocol.encode("LOBBY", payload)
                runCatching { writeLine(peer.writer, msg) }
            }
        }
    }

    private fun notifyLobby() {
        val names = getConnectedPlayerNames()
        post { listener?.onLobbyUpdated(names, currentRules, currentIsTeamMode, localPlayerId) }
    }

    private fun writeLine(writer: BufferedWriter, line: String) {
        writer.write(line)
        writer.newLine()
        writer.flush()
    }

    fun stopAll() {
        hostAccepting = false
        role = Role.NONE
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { clientSocket?.close() }
        clientSocket = null
        clientWriter = null
        for ((_, peer) in hostPeers) {
            runCatching { peer.socket.close() }
        }
        hostPeers.clear()
        hostPlayerNames.clear()
    }

    private fun post(block: () -> Unit) {
        mainHandler.post(block)
    }
}
