package tj.durak.game.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.gson.Gson
import tj.durak.game.R
import tj.durak.game.bluetooth.BluetoothGameManager
import tj.durak.game.bluetooth.BluetoothProtocol
import tj.durak.game.data.PrefsManager
import tj.durak.game.databinding.ActivityBluetoothLobbyBinding
import tj.durak.game.engine.DurakEngine
import tj.durak.game.engine.GameMode
import tj.durak.game.engine.GameRules

class BluetoothLobbyActivity : BaseActivity(), BluetoothGameManager.Listener {

    private lateinit var binding: ActivityBluetoothLobbyBinding
    private lateinit var prefs: PrefsManager
    private var bluetoothAdapter: BluetoothAdapter? = null
    private val discoveredDevices = LinkedHashMap<String, BluetoothDevice>()
    private var receiverRegistered = false
    private var gameStarted = false

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) {
            onPermissionsReady()
        } else {
            binding.tvBtStatus.text = getString(R.string.bt_perm_denied)
            binding.btnCreateTable.isEnabled = false
            binding.btnJoinTable.isEnabled = false
        }
    }

    private val enableBtLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        updateBluetoothState()
    }

    private val discoveryReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            if (BluetoothDevice.ACTION_FOUND == intent.action) {
                val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                }
                if (device != null && device.address != null) {
                    discoveredDevices[device.address] = device
                    refreshDeviceButtons()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBluetoothLobbyBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        bluetoothAdapter = btManager?.adapter

        binding.btnBack.setOnClickListener {
            BluetoothGameManager.stopAll()
            finish()
        }

        binding.etPlayerName.setText(getString(R.string.player_you))

        val playerCounts = (2..6).map { "$it" }
        binding.spinnerBtPlayers.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, playerCounts)
        binding.spinnerBtPlayers.setSelection(0)

        binding.switchBt2v2.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                binding.spinnerBtPlayers.setSelection(2) // 4 players
                binding.spinnerBtPlayers.isEnabled = false
            } else {
                binding.spinnerBtPlayers.isEnabled = true
            }
            if (BluetoothGameManager.role == BluetoothGameManager.Role.HOST) {
                BluetoothGameManager.updateHostRules(buildHostRules(), isChecked)
            }
        }

        binding.spinnerBtPlayers.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p0: AdapterView<*>?, p1: View?, p2: Int, p3: Long) {
                if (BluetoothGameManager.role == BluetoothGameManager.Role.HOST) {
                    BluetoothGameManager.updateHostRules(buildHostRules(), binding.switchBt2v2.isChecked)
                }
            }
            override fun onNothingSelected(p0: AdapterView<*>?) = Unit
        }

        binding.btnCreateTable.setOnClickListener { startHosting() }
        binding.btnJoinTable.setOnClickListener { openJoinPanel() }
        binding.btnDiscoverable.setOnClickListener { requestDiscoverable() }
        binding.btnScanDevices.setOnClickListener { startScan() }
        binding.btnStartBtGame.setOnClickListener { launchHostGame() }

        BluetoothGameManager.setListener(this)

        if (bluetoothAdapter == null) {
            binding.tvBtStatus.text = getString(R.string.bt_not_supported)
            binding.btnCreateTable.isEnabled = false
            binding.btnJoinTable.isEnabled = false
            return
        }

        checkAndRequestPermissions()
    }

    private fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
    }

    private fun hasAllPermissions(): Boolean {
        return requiredPermissions().all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun checkAndRequestPermissions() {
        if (hasAllPermissions()) {
            onPermissionsReady()
        } else {
            AlertDialog.Builder(this)
                .setTitle(R.string.bt_perm_title)
                .setMessage(R.string.bt_perm_rationale)
                .setPositiveButton(R.string.btn_ok) { _, _ ->
                    permLauncher.launch(requiredPermissions())
                }
                .setNegativeButton(R.string.btn_cancel) { _, _ ->
                    binding.tvBtStatus.text = getString(R.string.bt_perm_denied)
                    binding.btnCreateTable.isEnabled = false
                    binding.btnJoinTable.isEnabled = false
                }
                .setCancelable(false)
                .show()
        }
    }

    @SuppressLint("MissingPermission")
    private fun onPermissionsReady() {
        updateBluetoothState()
        val deviceName = runCatching { bluetoothAdapter?.name }.getOrNull()
        if (!deviceName.isNullOrBlank()) {
            binding.etPlayerName.setText(deviceName)
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateBluetoothState() {
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) {
            binding.tvBtStatus.text = getString(R.string.bt_disabled)
            enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } else {
            binding.tvBtStatus.text = getString(R.string.bt_title)
        }
    }

    private fun buildHostRules(): GameRules {
        val is2v2 = binding.switchBt2v2.isChecked
        val count = if (is2v2) 4 else (binding.spinnerBtPlayers.selectedItemPosition + 2)
        val base = prefs.lastRules
        return base.copy(
            mode = GameMode.BLUETOOTH,
            playerCount = count,
            isTeam2v2Enabled = is2v2
        )
    }

    @SuppressLint("MissingPermission")
    private fun startHosting() {
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) {
            updateBluetoothState()
            return
        }
        binding.panelHost.visibility = View.VISIBLE
        binding.panelClient.visibility = View.GONE

        val hostName = binding.etPlayerName.text?.toString()?.trim().takeUnless { it.isNullOrBlank() }
            ?: getString(R.string.player_you)
        val rules = buildHostRules()
        val is2v2 = binding.switchBt2v2.isChecked
        BluetoothGameManager.startHost(adapter, hostName, rules, is2v2)
        binding.tvBtStatus.text = getString(R.string.bt_host_waiting, 1, rules.playerCount)
    }

    @SuppressLint("MissingPermission")
    private fun requestDiscoverable() {
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180)
        }
        startActivity(intent)
    }

    @SuppressLint("MissingPermission")
    private fun openJoinPanel() {
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) {
            updateBluetoothState()
            return
        }
        BluetoothGameManager.stopAll()
        binding.panelHost.visibility = View.GONE
        binding.panelClient.visibility = View.VISIBLE

        discoveredDevices.clear()
        adapter.bondedDevices?.forEach { dev ->
            discoveredDevices[dev.address] = dev
        }
        refreshDeviceButtons()
    }

    @SuppressLint("MissingPermission")
    private fun startScan() {
        val adapter = bluetoothAdapter ?: return
        if (!receiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                discoveryReceiver,
                IntentFilter(BluetoothDevice.ACTION_FOUND),
                ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        }
        if (adapter.isDiscovering) adapter.cancelDiscovery()
        adapter.startDiscovery()
        binding.tvBtStatus.text = getString(R.string.bt_scan_devices)
    }

    @SuppressLint("MissingPermission")
    private fun refreshDeviceButtons() {
        binding.devicesListContainer.removeAllViews()
        for ((_, device) in discoveredDevices) {
            val label = "${device.name ?: "Bluetooth Device"} (${device.address})"
            val btn = MaterialButton(this).apply {
                text = label
                minHeight = (52 * resources.displayMetrics.density).toInt()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 10 }
                setOnClickListener {
                    runCatching { bluetoothAdapter?.cancelDiscovery() }
                    val myName = binding.etPlayerName.text?.toString()?.trim().takeUnless { it.isNullOrBlank() }
                        ?: getString(R.string.player_you)
                    binding.tvBtStatus.text = getString(R.string.bt_connecting, device.name ?: device.address)
                    BluetoothGameManager.connectToHost(device, myName)
                }
            }
            binding.devicesListContainer.addView(btn)
        }
    }

    private fun launchHostGame() {
        val rules = buildHostRules()
        val validation = DurakEngine.validateRules(rules)
        val finalRules = if (!validation.isValid) {
            rules.copy(playerCount = validation.maxAllowedPlayers)
        } else rules

        val connectedNames = BluetoothGameManager.getConnectedPlayerNames()
        val fillBots = binding.switchFillBots.isChecked
        val totalPlayers = if (fillBots) finalRules.playerCount else connectedNames.size.coerceAtLeast(2)
        val is2v2 = binding.switchBt2v2.isChecked && totalPlayers == 4
        val adjustedRules = finalRules.copy(playerCount = totalPlayers, isTeam2v2Enabled = is2v2)

        val names = (0 until totalPlayers).map { idx ->
            connectedNames.getOrElse(idx) { getString(R.string.player_bot_format, idx) }
        }
        val humanIds = BluetoothGameManager.getConnectedHumanIds().filter { it < totalPlayers }.toSet()

        val state = DurakEngine.startNewGame(
            rules = adjustedRules,
            playerNames = names,
            humanIndices = humanIds,
            isTeamMode = is2v2
        )
        gameStarted = true
        BluetoothGameManager.broadcastGameState(state)

        val intent = Intent(this, GameActivity::class.java).apply {
            putExtra(GameActivity.EXTRA_BT_HOST_INITIAL_STATE, Gson().toJson(state))
        }
        startActivity(intent)
        finish()
    }

    override fun onLobbyUpdated(
        playerNames: List<String>,
        rules: GameRules,
        isTeamMode: Boolean,
        localPlayerId: Int
    ) {
        binding.tvBtStatus.text = getString(R.string.bt_host_waiting, playerNames.size, rules.playerCount)
        binding.tvConnectedPlayers.text = playerNames.mapIndexed { i, n -> "${i + 1}. $n" }.joinToString("\n")
    }

    override fun onConnectedToHost() {
        binding.tvBtStatus.text = getString(R.string.bt_connected_waiting)
    }

    override fun onGameSnapshotReceived(snapshot: BluetoothProtocol.ClientGameSnapshot) {
        if (gameStarted) return
        gameStarted = true
        val intent = Intent(this, GameActivity::class.java).apply {
            putExtra(GameActivity.EXTRA_BT_CLIENT_INITIAL_SNAPSHOT, Gson().toJson(snapshot))
        }
        startActivity(intent)
        finish()
    }

    override fun onHostDisconnected() {
        binding.tvBtStatus.text = getString(R.string.bt_host_disconnected)
    }

    override fun onConnectionError(message: String) {
        binding.tvBtStatus.text = message
    }

    @SuppressLint("MissingPermission")
    override fun onDestroy() {
        super.onDestroy()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(discoveryReceiver) }
            receiverRegistered = false
        }
        runCatching { bluetoothAdapter?.cancelDiscovery() }
        if (!gameStarted) {
            BluetoothGameManager.stopAll()
        }
    }
}
