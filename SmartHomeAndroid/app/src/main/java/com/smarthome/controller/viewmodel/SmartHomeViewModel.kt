package com.smarthome.controller.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smarthome.controller.model.AtombergFanState
import com.smarthome.controller.model.LogEntry
import com.smarthome.controller.model.SamsungFridgeState
import com.smarthome.controller.model.SmartHomePrefs
import com.smarthome.controller.model.SmartHomeState
import com.smarthome.controller.model.VGuardInverterState
import com.smarthome.controller.model.WiproLightState
import com.smarthome.controller.protocol.AtombergApiClient
import com.smarthome.controller.protocol.DiscoveredTuyaDevice
import com.smarthome.controller.protocol.SmartThingsApiClient
import com.smarthome.controller.protocol.VGuardBleManager
import com.smarthome.controller.protocol.WiproTuyaLanClient
import com.smarthome.controller.widget.SmartHomeWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SmartHomeViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val _state = MutableStateFlow(SmartHomePrefs.load(appContext))
    val state: StateFlow<SmartHomeState> = _state.asStateFlow()

    private val vguardBle = VGuardBleManager(
        context = appContext,
        onConnectionChanged = { connected, name ->
            _state.update { s ->
                s.copy(inverter = s.inverter.copy(bleConnected = connected, bleName = name))
            }
            SmartHomeWidgetProvider.updateAllWidgets(appContext)
        },
        onTelemetryHex = { hex ->
            addLog("V-GUARD RX", "Telemetry: $hex")
        },
        onScanDeviceFound = { found ->
            _state.update { s ->
                val list = s.scannedBleDevices.filterNot { it.address == found.address } + found
                s.copy(scannedBleDevices = list.sortedByDescending { it.rssi })
            }
        },
        onLog = { msg, isErr -> addLog("BLE", msg, isErr) }
    )

    init {
        // Auto-reconnect already-paired V-Guard BLE & refresh Samsung Fridge temps on app launch
        val saved = _state.value
        if (!saved.demoMode) {
            if (saved.inverter.bleAddress.isNotBlank()) {
                vguardBle.connect(saved.inverter.bleAddress)
            }
            if (saved.fridge.stToken.isNotBlank() && saved.fridge.stDeviceId.isNotBlank()) {
                syncFridgeTemps { addLog("SMARTTHINGS", it) }
            }
        }
    }

    /**
     * 1-tap Auto-Connect across all 4 devices:
     * 1. Scans Wi-Fi UDP 6666/6667 to auto-fill Wipro DS12000 IP & Device ID
     * 2. Reconnects or auto-scans BLE for V-Guard Smart Pro 1200
     * 3. Auto-discovers Atomberg Fan ID if API Key + Refresh Token are saved
     * 4. Auto-discovers & syncs Samsung Fridge live temps if SmartThings Token is saved
     */
    fun autoConnectAll() {
        addLog("AUTO-CONNECT", "Starting automatic discovery & sync for all 4 devices...")
        val s = _state.value

        // 1. Wipro DS12000 local Wi-Fi UDP auto-discovery
        scanWiproOnWifi { devices, _ ->
            if (devices.isNotEmpty()) {
                val first = devices.first()
                saveWiproConfig(first.ip, first.deviceId, _state.value.light.tuyaLocalKey, _state.value.light.dpsVersion)
                addLog("AUTO-CONNECT", "Wipro DS12000 auto-filled: ${first.ip} (${first.deviceId})")
            }
        }

        // 2. V-Guard Smart Pro 1200 Bluetooth auto-connect / auto-scan
        if (s.inverter.bleAddress.isNotBlank()) {
            vguardBle.connect(s.inverter.bleAddress)
        } else {
            _state.update { it.copy(scannedBleDevices = emptyList(), isScanningBle = true) }
            vguardBle.startScan(autoConnectVGuard = true)
        }

        // 3. Atomberg Aris Contour auto-lookup if credentials saved
        if (s.fan.apiKey.isNotBlank() && s.fan.refreshToken.isNotBlank() && s.fan.deviceId.isBlank()) {
            fetchAtombergDevices(s.fan.apiKey, s.fan.refreshToken) { msg ->
                addLog("AUTO-CONNECT", "Atomberg: $msg")
            }
        }

        // 4. Samsung RT41HG6A22S8HL auto-lookup & live temp sync if SmartThings token saved
        if (s.fridge.stToken.isNotBlank()) {
            if (s.fridge.stDeviceId.isBlank()) {
                fetchSmartThingsDevices(s.fridge.stToken) { msg ->
                    addLog("AUTO-CONNECT", "Samsung: $msg")
                    if (_state.value.fridge.stDeviceId.isNotBlank()) {
                        syncFridgeTemps { syncMsg -> addLog("AUTO-CONNECT", syncMsg) }
                    }
                }
            } else {
                syncFridgeTemps { syncMsg -> addLog("AUTO-CONNECT", syncMsg) }
            }
        }
    }

    private fun addLog(tag: String, msg: String, isError: Boolean = false) {
        val entry = LogEntry(time = timeFmt.format(Date()), tag = tag, message = msg, isError = isError)
        _state.update { s -> s.copy(logs = (listOf(entry) + s.logs).take(60)) }
    }

    private fun persistAndRefreshWidget(newState: SmartHomeState) {
        SmartHomePrefs.save(appContext, newState)
        SmartHomeWidgetProvider.updateAllWidgets(appContext)
    }

    fun toggleDemoMode() {
        val next = !_state.value.demoMode
        _state.update { it.copy(demoMode = next) }
        persistAndRefreshWidget(_state.value)
        addLog("HUB", if (next) "Demo Mode ON" else "Live Hardware Mode ON (Phone Direct)")
    }

    fun applyScene(scene: String) {
        when (scene) {
            "welcome" -> {
                updateLight({ it.copy(power = true, brightness = 82, colorTemp = 3500) }, "Scene: Welcome Home")
                updateFan({ it.copy(power = true, speed = 3, led = true, sleep = false, timerCode = 0) }, JSONObject().put("power", true).put("speed", 3).put("led", true), "Scene: Welcome Home")
                updateFridge({ it.copy(mode = "normal", fridgeTempTarget = 3, freezerTempTarget = -19, powerCool = false, powerFreeze = false) }, JSONArray().put(SmartThingsApiClient.cmdSetTemp("cooler", 3)), "Scene: Welcome Home")
            }
            "sleep" -> {
                updateLight({ it.copy(power = true, brightness = 10, colorTemp = 2700) }, "Scene: Sleep Mode")
                updateFan({ it.copy(power = true, speed = 2, led = false, sleep = true, timerCode = 4) }, JSONObject().put("power", true).put("speed", 2).put("led", false).put("sleep", true).put("timer", 4), "Scene: Sleep Mode")
                updateFridge({ it.copy(aiEnergyMode = true, powerCool = false, powerFreeze = false) }, JSONArray().put(SmartThingsApiClient.cmdRapidCooling(false)), "Scene: Sleep Mode")
            }
            "alloff" -> {
                updateLight({ it.copy(power = false) }, "Scene: All Off")
                updateFan({ it.copy(power = false, led = false) }, JSONObject().put("power", false).put("led", false), "Scene: All Off")
            }
        }
    }

    // --- 1. WIPRO DS12000 (Direct Local Wi-Fi Tuya LAN) ---
    fun updateLight(transform: (WiproLightState) -> WiproLightState, summary: String) {
        val updated = transform(_state.value.light)
        _state.update { it.copy(light = updated) }
        persistAndRefreshWidget(_state.value)
        if (_state.value.demoMode) {
            addLog("DEMO", "Wipro DS12000: $summary")
            return
        }
        viewModelScope.launch {
            WiproTuyaLanClient.sendLightState(updated)
                .onSuccess { addLog("WIPRO LAN", "$summary ($it)") }
                .onFailure { addLog("WIPRO LAN", it.message ?: "Tuya LAN error", isError = true) }
        }
    }

    fun saveWiproConfig(ip: String, deviceId: String, localKey: String, dpsVersion: String) {
        val updated = _state.value.light.copy(
            localIp = ip.trim(),
            tuyaDeviceId = deviceId.trim(),
            tuyaLocalKey = localKey.trim(),
            dpsVersion = dpsVersion
        )
        _state.update { it.copy(light = updated) }
        persistAndRefreshWidget(_state.value)
        addLog("WIPRO", "Saved Tuya LAN config ($ip)")
    }

    fun scanWiproOnWifi(onComplete: (List<DiscoveredTuyaDevice>, String) -> Unit) {
        addLog("WIPRO SCAN", "Listening on Wi-Fi UDP 6666/6667 for Wipro DS12000...")
        viewModelScope.launch {
            WiproTuyaLanClient.scanLocalTuyaDevices(appContext)
                .onSuccess { list ->
                    if (list.isEmpty()) {
                        addLog("WIPRO SCAN", "No Tuya/Wipro beacons heard yet — make sure tablet & batten are on the same Wi-Fi.", isError = true)
                        onComplete(emptyList(), "No devices found yet. Ensure tablet and Wipro batten are on the same Wi-Fi router and try again.")
                    } else {
                        val first = list.first()
                        addLog("WIPRO SCAN", "Found ${list.size} device(s): ${first.ip} (${first.deviceId}, v${first.version})")
                        onComplete(list, "Found ${list.size} Tuya/Wipro device(s)! Tap a device below to auto-fill IP & Device ID.")
                    }
                }
                .onFailure { err ->
                    addLog("WIPRO SCAN", err.message ?: "Scan error", isError = true)
                    onComplete(emptyList(), "Scan error: ${err.message}")
                }
        }
    }

    fun fetchWiproLocalKey(
        regionUrl: String,
        accessId: String,
        accessSecret: String,
        deviceId: String,
        onComplete: (localKey: String?, message: String) -> Unit
    ) {
        viewModelScope.launch {
            WiproTuyaLanClient.fetchLocalKeyFromTuyaCloud(regionUrl, accessId, accessSecret, deviceId)
                .onSuccess { (key, name) ->
                    addLog("WIPRO CLOUD", "Fetched Local Key for $name automatically!")
                    onComplete(key, "Auto-filled Local Key for $name!")
                }
                .onFailure { err ->
                    addLog("WIPRO CLOUD", err.message ?: "Cloud key fetch failed", isError = true)
                    onComplete(null, "Error: ${err.message}")
                }
        }
    }

    // --- 2. ATOMBERG ARIS CONTOUR (Direct API v2) ---
    fun updateFan(transform: (AtombergFanState) -> AtombergFanState, apiCommand: JSONObject, summary: String) {
        val updated = transform(_state.value.fan)
        _state.update { it.copy(fan = updated) }
        persistAndRefreshWidget(_state.value)
        if (_state.value.demoMode) {
            addLog("DEMO", "Atomberg Aris: $summary")
            return
        }
        viewModelScope.launch {
            AtombergApiClient.sendCommand(updated, apiCommand)
                .onSuccess { addLog("ATOMBERG", "$summary ($it)") }
                .onFailure { addLog("ATOMBERG", it.message ?: "Atomberg API error", isError = true) }
        }
    }

    fun saveAtombergConfig(apiKey: String, refreshToken: String, deviceId: String) {
        val updated = _state.value.fan.copy(
            apiKey = apiKey.trim(),
            refreshToken = refreshToken.trim(),
            deviceId = deviceId.trim()
        )
        _state.update { it.copy(fan = updated) }
        persistAndRefreshWidget(_state.value)
        addLog("ATOMBERG", "Saved Atomberg Developer API credentials")
    }

    fun fetchAtombergDevicesList(
        apiKey: String,
        refreshToken: String,
        onResult: (List<Pair<String, String>>, String) -> Unit
    ) {
        viewModelScope.launch {
            AtombergApiClient.fetchDevices(apiKey, refreshToken)
                .onSuccess { list ->
                    if (list.isEmpty()) {
                        onResult(emptyList(), "No Atomberg Wi-Fi fans found on this account.")
                    } else {
                        val first = list.first()
                        saveAtombergConfig(apiKey, refreshToken, first.first)
                        onResult(list, "Found ${list.size} fan(s)! Tap one to select.")
                    }
                }
                .onFailure { onResult(emptyList(), "Error: ${it.message}") }
        }
    }

    fun fetchAtombergDevices(apiKey: String, refreshToken: String, onResult: (String) -> Unit) {
        fetchAtombergDevicesList(apiKey, refreshToken) { list, msg ->
            onResult(if (list.isNotEmpty()) "Auto-filled: ${list.first().second} (${list.first().first})" else msg)
        }
    }

    // --- 3. SAMSUNG BESPOKE 396L RT41HG6A22S8HL (Direct SmartThings API v1) ---
    fun updateFridge(transform: (SamsungFridgeState) -> SamsungFridgeState, commands: JSONArray?, summary: String) {
        val updated = transform(_state.value.fridge)
        _state.update { it.copy(fridge = updated) }
        persistAndRefreshWidget(_state.value)
        if (_state.value.demoMode || commands == null || commands.length() == 0) {
            addLog(if (_state.value.demoMode) "DEMO" else "FRIDGE", "Samsung RT41: $summary")
            return
        }
        viewModelScope.launch {
            SmartThingsApiClient.sendCommands(updated, commands)
                .onSuccess { addLog("SMARTTHINGS", "$summary ($it)") }
                .onFailure { addLog("SMARTTHINGS", it.message ?: "SmartThings error", isError = true) }
        }
    }

    fun saveSmartThingsConfig(token: String, deviceId: String) {
        val updated = _state.value.fridge.copy(stToken = token.trim(), stDeviceId = deviceId.trim())
        _state.update { it.copy(fridge = updated) }
        persistAndRefreshWidget(_state.value)
        addLog("SMARTTHINGS", "Saved Samsung SmartThings credentials")
    }

    fun fetchSmartThingsDevicesList(
        token: String,
        onResult: (List<Pair<String, String>>, String) -> Unit
    ) {
        viewModelScope.launch {
            SmartThingsApiClient.fetchDevices(token)
                .onSuccess { list ->
                    val match = list.firstOrNull { (_, label) ->
                        label.contains("fridge", true) || label.contains("refrigerator", true) || label.contains("rt41", true)
                    } ?: list.firstOrNull()
                    if (match == null) {
                        onResult(emptyList(), "No SmartThings devices found.")
                    } else {
                        saveSmartThingsConfig(token, match.first)
                        syncFridgeTemps { }
                        onResult(list, "Found ${list.size} device(s)! Auto-selected ${match.second}.")
                    }
                }
                .onFailure { onResult(emptyList(), "Error: ${it.message}") }
        }
    }

    fun fetchSmartThingsDevices(token: String, onResult: (String) -> Unit) {
        fetchSmartThingsDevicesList(token) { list, msg ->
            onResult(if (list.isNotEmpty()) msg else msg)
        }
    }

    fun syncFridgeTemps(onResult: (String) -> Unit) {
        val f = _state.value.fridge
        viewModelScope.launch {
            SmartThingsApiClient.fetchStatus(f.stToken, f.stDeviceId)
                .onSuccess { live ->
                    _state.update { s ->
                        s.copy(
                            fridge = s.fridge.copy(
                                fridgeTempCurrent = live.coolerTemp ?: s.fridge.fridgeTempCurrent,
                                fridgeTempTarget = live.coolerSetpoint ?: s.fridge.fridgeTempTarget,
                                freezerTempCurrent = live.freezerTemp ?: s.fridge.freezerTempCurrent,
                                freezerTempTarget = live.freezerSetpoint ?: s.fridge.freezerTempTarget,
                                doorOpen = live.doorOpen ?: s.fridge.doorOpen
                            )
                        )
                    }
                    persistAndRefreshWidget(_state.value)
                    onResult("Synced: Fridge ${live.coolerTemp ?: "?"}°C, Freezer ${live.freezerTemp ?: "?"}°C")
                }
                .onFailure { onResult("Sync error: ${it.message}") }
        }
    }

    // --- 4. V-GUARD SMART PRO 1200 (Direct Phone BLE GATT) ---
    fun startBleScan(autoConnectVGuard: Boolean = false) {
        _state.update { it.copy(scannedBleDevices = emptyList(), isScanningBle = true) }
        vguardBle.startScan(autoConnectVGuard = autoConnectVGuard)
    }

    fun stopBleScan() {
        vguardBle.stopScan()
        _state.update { it.copy(isScanningBle = false) }
    }

    fun connectVGuardBle(address: String, name: String) {
        _state.update {
            it.copy(
                demoMode = false,
                isScanningBle = false,
                inverter = it.inverter.copy(bleAddress = address, bleName = name)
            )
        }
        persistAndRefreshWidget(_state.value)
        vguardBle.connect(address)
    }

    fun disconnectVGuardBle() {
        vguardBle.disconnect()
        _state.update { it.copy(inverter = it.inverter.copy(bleConnected = false)) }
    }

    fun updateInverter(
        transform: (VGuardInverterState) -> VGuardInverterState,
        registerByte: Int,
        registerValue: Int,
        summary: String
    ) {
        val updated = transform(_state.value.inverter)
        _state.update { it.copy(inverter = updated) }
        persistAndRefreshWidget(_state.value)
        if (_state.value.demoMode) {
            val hex = VGuardBleManager.toHex(VGuardBleManager.buildFrame(registerByte, registerValue))
            addLog("DEMO", "V-Guard 1200: $summary [$hex]")
            return
        }
        vguardBle.sendRegister(registerByte, registerValue)
    }

    fun sendCustomVGuardRegister(regHex: String, value: Int) {
        val reg = regHex.removePrefix("0x").removePrefix("0X").toIntOrNull(16)
        if (reg == null || reg !in 0..255) {
            addLog("V-GUARD", "Invalid hex register: $regHex", isError = true)
            return
        }
        if (_state.value.demoMode) {
            val hex = VGuardBleManager.toHex(VGuardBleManager.buildFrame(reg, value))
            addLog("DEMO", "V-Guard custom frame ready: [$hex]")
            return
        }
        vguardBle.sendRegister(reg, value)
    }

    override fun onCleared() {
        vguardBle.stopScan()
        vguardBle.disconnect()
        super.onCleared()
    }
}
