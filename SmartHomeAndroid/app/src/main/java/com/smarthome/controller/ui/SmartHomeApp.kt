package com.smarthome.controller.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smarthome.controller.protocol.DiscoveredTuyaDevice
import com.smarthome.controller.protocol.SmartThingsApiClient
import com.smarthome.controller.protocol.VGuardBleManager
import com.smarthome.controller.viewmodel.SmartHomeViewModel
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

private val HubColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    secondary = Color(0xFFA78BFA),
    background = Color(0xFF0B1120),
    surface = Color(0xFF162033)
)

@Composable
fun SmartHomeApp(vm: SmartHomeViewModel, onRequestBlePermissions: () -> Unit) {
    val state by vm.state.collectAsState()
    var activeDialog by remember { mutableStateOf<String?>(null) }

    MaterialTheme(colorScheme = HubColors) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0B1120))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val isTablet = maxWidth >= 600.dp

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (isTablet) 20.dp else 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Smart Home Hub", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text("Redmi Pad & Phone • No PC Needed", fontSize = 12.sp, color = Color(0xFF94A3B8))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = {
                                onRequestBlePermissions()
                                vm.autoConnectAll()
                            }) {
                                Text("Auto-Connect", fontSize = 12.sp)
                            }
                            FilterChip(
                                selected = !state.demoMode,
                                onClick = { vm.toggleDemoMode() },
                                label = { Text(if (state.demoMode) "Demo Mode" else "Live Mode") }
                            )
                        }
                    }
                }

                item {
                    // Quick Scenes
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.applyScene("welcome") }, modifier = Modifier.weight(1f)) {
                            Text("Welcome", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { vm.applyScene("sleep") }, modifier = Modifier.weight(1f)) {
                            Text("Sleep", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { vm.applyScene("alloff") }, modifier = Modifier.weight(1f)) {
                            Text("All Off", fontSize = 12.sp)
                        }
                    }
                }

                if (isTablet) {
                    // 2x2 Tablet Wall-Panel Grid (ideal for Redmi Pad 10.6")
                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box(modifier = Modifier.weight(1f)) {
                                WiproLightCard(state, vm, onSetup = { activeDialog = "light" })
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                AtombergFanCard(state, vm, onSetup = { activeDialog = "fan" })
                            }
                        }
                    }
                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box(modifier = Modifier.weight(1f)) {
                                SamsungFridgeCard(state, vm, onSetup = { activeDialog = "fridge" })
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                VGuardInverterCard(state, vm, onSetup = {
                                    onRequestBlePermissions()
                                    activeDialog = "inverter"
                                })
                            }
                        }
                    }
                } else {
                    item { WiproLightCard(state, vm, onSetup = { activeDialog = "light" }) }
                    item { AtombergFanCard(state, vm, onSetup = { activeDialog = "fan" }) }
                    item { SamsungFridgeCard(state, vm, onSetup = { activeDialog = "fridge" }) }
                    item {
                        VGuardInverterCard(state, vm, onSetup = {
                            onRequestBlePermissions()
                            activeDialog = "inverter"
                        })
                    }
                }

                // Activity Log
                item {
                    Text("Activity & Protocol Log", color = Color(0xFF94A3B8), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                items(state.logs.take(15)) { entry ->
                    Text(
                        text = "${entry.time} [${entry.tag}] ${entry.message}",
                        color = if (entry.isError) Color(0xFFFDA4AF) else Color(0xFFCBD5E1),
                        fontSize = 11.sp
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    // Setup Dialogs
    when (activeDialog) {
        "light" -> WiproSetupDialog(vm = vm, onDismiss = { activeDialog = null })
        "fan" -> AtombergSetupDialog(vm = vm, onDismiss = { activeDialog = null })
        "fridge" -> SmartThingsSetupDialog(vm = vm, onDismiss = { activeDialog = null })
        "inverter" -> VGuardBleDialog(vm = vm, onDismiss = {
            vm.stopBleScan()
            activeDialog = null
        })
    }
}

@Composable
private fun WiproLightCard(
    state: com.smarthome.controller.model.SmartHomeState,
    vm: SmartHomeViewModel,
    onSetup: () -> Unit
) {
    DeviceCard(
        title = "Wipro Next 20W Batten",
        subtitle = "DS12000 • Local Wi-Fi Tuya LAN",
        accent = Color(0xFFFBBF24),
        isOn = state.light.power,
        onToggle = {
            vm.updateLight({ it.copy(power = !it.power) }, if (!state.light.power) "Turned ON" else "Turned OFF")
        },
        onSetupClick = onSetup
    ) {
        Text("Brightness: ${state.light.brightness}%", color = Color(0xFFCBD5E1), fontSize = 13.sp)
        Slider(
            value = state.light.brightness.toFloat(),
            onValueChange = { v ->
                vm.updateLight({ it.copy(power = true, brightness = v.roundToInt()) }, "Brightness ${v.roundToInt()}%")
            },
            valueRange = 10f..100f
        )
        Text("Color Temp: ${state.light.colorTemp}K (2700K–6500K)", color = Color(0xFFCBD5E1), fontSize = 13.sp)
        Slider(
            value = state.light.colorTemp.toFloat(),
            onValueChange = { v ->
                val k = (v / 100f).roundToInt() * 100
                vm.updateLight({ it.copy(power = true, colorTemp = k) }, "Color Temp ${k}K")
            },
            valueRange = 2700f..6500f
        )
    }
}

@Composable
private fun AtombergFanCard(
    state: com.smarthome.controller.model.SmartHomeState,
    vm: SmartHomeViewModel,
    onSetup: () -> Unit
) {
    DeviceCard(
        title = "Atomberg Aris Contour",
        subtitle = "BLDC Ceiling Fan • Direct API v2",
        accent = Color(0xFF38BDF8),
        isOn = state.fan.power,
        onToggle = {
            val next = !state.fan.power
            vm.updateFan({ it.copy(power = next) }, JSONObject().put("power", next), if (next) "Turned ON" else "Turned OFF")
        },
        onSetupClick = onSetup
    ) {
        Text("Speed (1–6 Boost): ${if (state.fan.speed == 6) "6 (Boost)" else state.fan.speed}", color = Color(0xFFCBD5E1), fontSize = 13.sp)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (spd in 1..6) {
                FilterChip(
                    selected = state.fan.speed == spd,
                    onClick = {
                        vm.updateFan(
                            { it.copy(power = true, speed = spd) },
                            JSONObject().put("power", true).put("speed", spd),
                            "Speed $spd"
                        )
                    },
                    label = { Text(if (spd == 6) "6⚡" else "$spd", fontSize = 12.sp) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Moonbeam LED Ring", color = Color.White, fontSize = 14.sp)
            Switch(
                checked = state.fan.led,
                onCheckedChange = { on ->
                    vm.updateFan({ it.copy(led = on) }, JSONObject().put("led", on), if (on) "LED ON" else "LED OFF")
                }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Sleep Mode (−1 speed / 2h)", color = Color.White, fontSize = 14.sp)
            Switch(
                checked = state.fan.sleep,
                onCheckedChange = { on ->
                    vm.updateFan({ it.copy(power = true, sleep = on) }, JSONObject().put("sleep", on), if (on) "Sleep ON" else "Sleep OFF")
                }
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0 to "Off", 1 to "1h", 2 to "2h", 3 to "3h", 4 to "6h").forEach { (code, lbl) ->
                FilterChip(
                    selected = state.fan.timerCode == code,
                    onClick = {
                        vm.updateFan({ it.copy(timerCode = code) }, JSONObject().put("timer", code), "Timer $lbl")
                    },
                    label = { Text(lbl, fontSize = 11.sp) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SamsungFridgeCard(
    state: com.smarthome.controller.model.SmartHomeState,
    vm: SmartHomeViewModel,
    onSetup: () -> Unit
) {
    DeviceCard(
        title = "Samsung Bespoke 396L",
        subtitle = "RT41HG6A22S8HL • SmartThings API",
        accent = Color(0xFF34D399),
        isOn = state.fridge.power,
        onToggle = {
            vm.updateFridge({ it.copy(power = !it.power) }, null, "Toggled cooling status")
        },
        onSetupClick = onSetup
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Fridge: ${state.fridge.fridgeTempTarget}°C (Now ${state.fridge.fridgeTempCurrent}°C)", color = Color.White, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        val t = (state.fridge.fridgeTempTarget - 1).coerceAtLeast(1)
                        vm.updateFridge({ it.copy(fridgeTempTarget = t) }, JSONArray().put(SmartThingsApiClient.cmdSetTemp("cooler", t)), "Fridge $t°C")
                    }) { Text("−") }
                    OutlinedButton(onClick = {
                        val t = (state.fridge.fridgeTempTarget + 1).coerceAtMost(7)
                        vm.updateFridge({ it.copy(fridgeTempTarget = t) }, JSONArray().put(SmartThingsApiClient.cmdSetTemp("cooler", t)), "Fridge $t°C")
                    }) { Text("+") }
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Freezer: ${state.fridge.freezerTempTarget}°C", color = Color.White, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        val t = (state.fridge.freezerTempTarget - 1).coerceAtLeast(-23)
                        vm.updateFridge({ it.copy(freezerTempTarget = t) }, JSONArray().put(SmartThingsApiClient.cmdSetTemp("freezer", t)), "Freezer $t°C")
                    }) { Text("−") }
                    OutlinedButton(onClick = {
                        val t = (state.fridge.freezerTempTarget + 1).coerceAtMost(-15)
                        vm.updateFridge({ it.copy(freezerTempTarget = t) }, JSONArray().put(SmartThingsApiClient.cmdSetTemp("freezer", t)), "Freezer $t°C")
                    }) { Text("+") }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.fridge.powerCool,
                onClick = {
                    val next = !state.fridge.powerCool
                    vm.updateFridge({ it.copy(powerCool = next) }, JSONArray().put(SmartThingsApiClient.cmdRapidCooling(next)), if (next) "Power Cool ON" else "Power Cool OFF")
                },
                label = { Text("Power Cool") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = state.fridge.powerFreeze,
                onClick = {
                    val next = !state.fridge.powerFreeze
                    vm.updateFridge({ it.copy(powerFreeze = next) }, JSONArray().put(SmartThingsApiClient.cmdRapidFreezing(next)), if (next) "Power Freeze ON" else "Power Freeze OFF")
                },
                label = { Text("Power Freeze") },
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("normal" to "Norm", "extra_fridge" to "Extra", "seasonal" to "Seas", "vacation" to "Away", "home_alone" to "Alone").forEach { (m, lbl) ->
                FilterChip(
                    selected = state.fridge.mode == m,
                    onClick = { vm.updateFridge({ it.copy(mode = m) }, null, "5-in-1 Mode: $lbl") },
                    label = { Text(lbl, fontSize = 10.sp) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun VGuardInverterCard(
    state: com.smarthome.controller.model.SmartHomeState,
    vm: SmartHomeViewModel,
    onSetup: () -> Unit
) {
    val inv = state.inverter
    DeviceCard(
        title = "V-Guard Smart Pro 1200",
        subtitle = if (inv.bleConnected) "Connected BLE • ${inv.bleName}" else "1000VA Pure Sine • Direct Offline BLE",
        accent = Color(0xFFA78BFA),
        isOn = inv.power,
        onToggle = {
            val next = !inv.power
            vm.updateInverter({ it.copy(power = next) }, VGuardBleManager.REG_OUTPUT_POWER, if (next) 1 else 0, if (next) "Output ON (0x16)" else "Output OFF (0x16)")
        },
        onSetupClick = onSetup
    ) {
        Text("Battery: ${inv.batteryPercent}% (${inv.batteryVoltage}V) • Load: ${inv.loadPercent}%", color = Color(0xFFCBD5E1), fontSize = 13.sp)
        LinearProgressIndicator(
            progress = { (inv.batteryPercent / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(7.dp),
            color = Color(0xFF34D399)
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ups" to "UPS", "normal" to "Norm", "appliance" to "1000W", "holiday" to "Away").forEachIndexed { idx, (m, lbl) ->
                FilterChip(
                    selected = inv.mode == m,
                    onClick = { vm.updateInverter({ it.copy(mode = m) }, VGuardBleManager.REG_MODE, idx, "Mode → $lbl") },
                    label = { Text(lbl, fontSize = 11.sp) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Turbo Charge (18A / +30%)", color = Color.White, fontSize = 14.sp)
            Switch(
                checked = inv.turboCharge,
                onCheckedChange = { on ->
                    vm.updateInverter({ it.copy(turboCharge = on) }, VGuardBleManager.REG_TURBO_CHARGE, if (on) 1 else 0, if (on) "Turbo Charge ON" else "Turbo Charge OFF")
                }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Force Battery Backup (0x2E)", color = Color.White, fontSize = 14.sp)
            Switch(
                checked = inv.forceBackup,
                onCheckedChange = { on ->
                    vm.updateInverter({ it.copy(forceBackup = on, gridAvailable = !on) }, VGuardBleManager.REG_MAINS_GRID, if (on) 0 else 1, if (on) "Force Cut (0x2E=0)" else "Restore Grid (0x2E=1)")
                }
            )
        }
    }
}

@Composable
private fun DeviceCard(
    title: String,
    subtitle: String,
    accent: Color,
    isOn: Boolean,
    onToggle: () -> Unit,
    onSetupClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF162033)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(subtitle, fontSize = 11.sp, color = Color(0xFF94A3B8))
                }
                Button(
                    onClick = onToggle,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isOn) accent else Color(0xFF334155),
                        contentColor = if (isOn) Color(0xFF0B1120) else Color.White
                    )
                ) {
                    Text(if (isOn) "ON" else "OFF", fontWeight = FontWeight.Bold)
                }
            }
            content()
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onSetupClick) {
                    Text("Connect / Configure ⚙", color = Color(0xFF7DD3FC))
                }
            }
        }
    }
}

@Composable
private fun WiproSetupDialog(vm: SmartHomeViewModel, onDismiss: () -> Unit) {
    val light = vm.state.collectAsState().value.light
    var ip by remember { mutableStateOf(light.localIp) }
    var devId by remember { mutableStateOf(light.tuyaDeviceId) }
    var key by remember { mutableStateOf(light.tuyaLocalKey) }
    var ver by remember { mutableStateOf(light.dpsVersion) }

    var isScanning by remember { mutableStateOf(false) }
    var scanMsg by remember { mutableStateOf("") }
    var foundDevices by remember { mutableStateOf<List<DiscoveredTuyaDevice>>(emptyList()) }

    var showCloudHelper by remember { mutableStateOf(false) }
    var tuyaRegion by remember { mutableStateOf("https://openapi.tuyain.com") }
    var accessId by remember { mutableStateOf("") }
    var accessSecret by remember { mutableStateOf("") }
    var cloudMsg by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Wipro DS12000 (Auto-Discover + LAN)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Step 1: Tap Scan Wi-Fi to automatically find your Wipro batten's Local IP and Device ID on your home network.",
                    fontSize = 12.sp
                )
                Button(
                    onClick = {
                        isScanning = true
                        scanMsg = "Scanning Wi-Fi for ~6 seconds..."
                        vm.scanWiproOnWifi { devices, msg ->
                            isScanning = false
                            foundDevices = devices
                            scanMsg = msg
                            if (devices.size == 1) {
                                ip = devices[0].ip
                                devId = devices[0].deviceId
                            }
                        }
                    },
                    enabled = !isScanning,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isScanning) "Scanning Wi-Fi..." else "Scan Wi-Fi (Auto-Fill IP & ID)")
                }

                if (scanMsg.isNotEmpty()) {
                    Text(scanMsg, fontSize = 11.sp, color = Color(0xFF7DD3FC))
                }

                foundDevices.forEach { d ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                ip = d.ip
                                devId = d.deviceId
                                scanMsg = "Selected ${d.ip} (${d.deviceId})"
                            },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A))
                    ) {
                        Text(
                            "IP: ${d.ip} • ID: ${d.deviceId} (v${d.version})",
                            modifier = Modifier.padding(10.dp),
                            fontSize = 11.sp,
                            color = Color.White
                        )
                    }
                }

                OutlinedTextField(value = ip, onValueChange = { ip = it }, label = { Text("Batten Local IP (auto-filled)") })
                OutlinedTextField(value = devId, onValueChange = { devId = it }, label = { Text("Tuya Device ID (auto-filled)") })
                OutlinedTextField(value = key, onValueChange = { key = it }, label = { Text("16-char Tuya Local Key") })

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = ver == "v2", onClick = { ver = "v2" }, label = { Text("DPS v2 (20–23)") })
                    FilterChip(selected = ver == "v1", onClick = { ver = "v1" }, label = { Text("DPS v1 (1–4)") })
                }

                TextButton(onClick = { showCloudHelper = !showCloudHelper }) {
                    Text(
                        if (showCloudHelper) "Hide Auto-Fetch Local Key ▲" else "Auto-Fetch Local Key from Tuya Cloud ▼",
                        color = Color(0xFFFBBF24),
                        fontSize = 12.sp
                    )
                }

                if (showCloudHelper) {
                    Text(
                        "Tuya devices never broadcast their encryption Local Key over Wi-Fi for security. Enter your free iot.tuya.com keys once to fetch it automatically:",
                        fontSize = 11.sp,
                        color = Color(0xFF94A3B8)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "https://openapi.tuyain.com" to "India",
                            "https://openapi.tuyaeu.com" to "EU",
                            "https://openapi.tuyaus.com" to "US"
                        ).forEach { (url, lbl) ->
                            FilterChip(
                                selected = tuyaRegion == url,
                                onClick = { tuyaRegion = url },
                                label = { Text(lbl, fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedTextField(value = accessId, onValueChange = { accessId = it }, label = { Text("Tuya Cloud Access ID") })
                    OutlinedTextField(value = accessSecret, onValueChange = { accessSecret = it }, label = { Text("Tuya Cloud Access Secret") })
                    OutlinedButton(
                        onClick = {
                            cloudMsg = "Fetching Local Key..."
                            vm.fetchWiproLocalKey(tuyaRegion, accessId, accessSecret, devId) { fetchedKey, msg ->
                                cloudMsg = msg
                                if (!fetchedKey.isNullOrEmpty()) key = fetchedKey
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Auto-Fetch 16-char Local Key") }
                    if (cloudMsg.isNotEmpty()) {
                        Text(cloudMsg, fontSize = 11.sp, color = Color(0xFF6EE7B7))
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                vm.saveWiproConfig(ip, devId, key, ver)
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AtombergSetupDialog(vm: SmartHomeViewModel, onDismiss: () -> Unit) {
    val fan = vm.state.collectAsState().value.fan
    var apiKey by remember { mutableStateOf(fan.apiKey) }
    var refresh by remember { mutableStateOf(fan.refreshToken) }
    var devId by remember { mutableStateOf(fan.deviceId) }
    var status by remember { mutableStateOf("") }
    var discovered by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Atomberg Aris Contour (Auto-Find Fan)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("1-time setup: Open Atomberg Home app → Settings → Enable Developer Mode, paste your API Key & Refresh Token, then tap Auto-Find Fan.", fontSize = 12.sp)
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API Key (x-api-key)") })
                OutlinedTextField(value = refresh, onValueChange = { refresh = it }, label = { Text("Refresh Token") })
                Button(
                    onClick = {
                        status = "Fetching your Atomberg fans..."
                        vm.fetchAtombergDevicesList(apiKey, refresh) { list, res ->
                            discovered = list
                            status = res
                            if (list.isNotEmpty()) devId = list.first().first
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Auto-Find My Atomberg Fan") }
                discovered.forEach { (id, name) ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                devId = id
                                status = "Selected $name ($id)"
                            },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A))
                    ) {
                        Text("$name • $id", modifier = Modifier.padding(10.dp), fontSize = 12.sp, color = Color.White)
                    }
                }
                OutlinedTextField(value = devId, onValueChange = { devId = it }, label = { Text("Device ID (auto-filled)") })
                if (status.isNotEmpty()) Text(status, fontSize = 12.sp, color = Color(0xFF7DD3FC))
            }
        },
        confirmButton = {
            Button(onClick = {
                vm.saveAtombergConfig(apiKey, refresh, devId)
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun SmartThingsSetupDialog(vm: SmartHomeViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val fridge = vm.state.collectAsState().value.fridge
    var token by remember { mutableStateOf(fridge.stToken) }
    var devId by remember { mutableStateOf(fridge.stDeviceId) }
    var status by remember { mutableStateOf("") }
    var discovered by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Samsung RT41HG6A22S8HL (Auto-Find)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("1-time setup: Tap below to generate a SmartThings Personal Access Token, paste it, and tap Auto-Find My Fridge.", fontSize = 12.sp)
                OutlinedButton(
                    onClick = {
                        runCatching {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://account.smartthings.com/tokens")))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Open SmartThings Token Page ↗") }
                OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("SmartThings Token") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            status = "Finding your Samsung Fridge..."
                            vm.fetchSmartThingsDevicesList(token) { list, res ->
                                discovered = list
                                status = res
                                devId = vm.state.value.fridge.stDeviceId
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Auto-Find Fridge") }
                    OutlinedButton(onClick = {
                        vm.saveSmartThingsConfig(token, devId)
                        status = "Syncing..."
                        vm.syncFridgeTemps { status = it }
                    }) { Text("Sync Temps") }
                }
                discovered.forEach { (id, label) ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                devId = id
                                status = "Selected $label ($id)"
                            },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A))
                    ) {
                        Text("$label • $id", modifier = Modifier.padding(10.dp), fontSize = 11.sp, color = Color.White)
                    }
                }
                OutlinedTextField(value = devId, onValueChange = { devId = it }, label = { Text("Fridge Device ID (auto-filled)") })
                if (status.isNotEmpty()) Text(status, fontSize = 12.sp, color = Color(0xFF6EE7B7))
            }
        },
        confirmButton = {
            Button(onClick = {
                vm.saveSmartThingsConfig(token, devId)
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun VGuardBleDialog(vm: SmartHomeViewModel, onDismiss: () -> Unit) {
    val state by vm.state.collectAsState()
    var regHex by remember { mutableStateOf("0x16") }
    var regVal by remember { mutableStateOf("1") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("V-Guard Smart Pro 1200 (Auto-Pair BLE)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    if (state.inverter.bleConnected) "Connected to ${state.inverter.bleName} (auto-reconnects on launch)"
                    else "Tap Auto-Find V-Guard to detect and pair your inverter automatically over Bluetooth (Service 0003cdd0).",
                    fontSize = 12.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { if (state.isScanningBle) vm.stopBleScan() else vm.startBleScan(autoConnectVGuard = true) }) {
                        Text(if (state.isScanningBle) "Stop Scan" else "Auto-Find V-Guard")
                    }
                    if (state.inverter.bleConnected) {
                        OutlinedButton(onClick = { vm.disconnectVGuardBle() }) { Text("Disconnect") }
                    }
                }
                state.scannedBleDevices.take(6).forEach { d ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.connectVGuardBle(d.address, d.name) },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A))
                    ) {
                        Text(
                            "${d.name} (${d.address}) • ${d.rssi} dBm",
                            modifier = Modifier.padding(10.dp),
                            fontSize = 12.sp,
                            color = Color.White
                        )
                    }
                }
                Text("Custom 8-byte Register Test (0x16=Power, 0x2E=Grid):", fontSize = 11.sp, color = Color(0xFF94A3B8))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = regHex, onValueChange = { regHex = it }, label = { Text("Reg") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = regVal, onValueChange = { regVal = it }, label = { Text("Val") }, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { vm.sendCustomVGuardRegister(regHex, regVal.toIntOrNull() ?: 0) }) { Text("Send") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
