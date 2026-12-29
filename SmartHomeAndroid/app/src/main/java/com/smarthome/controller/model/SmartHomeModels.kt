package com.smarthome.controller.model

import android.content.Context
import org.json.JSONObject

data class WiproLightState(
    val power: Boolean = true,
    val brightness: Int = 80, // 10..100%
    val colorTemp: Int = 4000, // 2700..6500K
    val localIp: String = "",
    val tuyaDeviceId: String = "",
    val tuyaLocalKey: String = "",
    val dpsVersion: String = "v2" // v2 (20..23) or v1 (1..4)
)

data class AtombergFanState(
    val power: Boolean = true,
    val speed: Int = 3, // 1..6 (6 = Boost)
    val led: Boolean = false,
    val sleep: Boolean = false,
    val timerCode: Int = 0, // 0=Off, 1=1h, 2=2h, 3=3h, 4=6h
    val apiKey: String = "",
    val refreshToken: String = "",
    val deviceId: String = ""
)

data class SamsungFridgeState(
    val power: Boolean = true,
    val fridgeTempTarget: Int = 3, // 1..7 °C
    val fridgeTempCurrent: Double = 3.2,
    val freezerTempTarget: Int = -19, // -23..-15 °C
    val freezerTempCurrent: Double = -18.8,
    val mode: String = "normal", // normal | extra_fridge | seasonal | vacation | home_alone
    val powerCool: Boolean = false,
    val powerFreeze: Boolean = false,
    val aiEnergyMode: Boolean = true,
    val doorOpen: Boolean = false,
    val stToken: String = "",
    val stDeviceId: String = ""
)

data class VGuardInverterState(
    val power: Boolean = true, // Reg 0x16
    val forceBackup: Boolean = false, // Reg 0x2E
    val mode: String = "ups", // ups | normal | appliance | holiday
    val turboCharge: Boolean = false,
    val buzzerMute: Boolean = false,
    val gridAvailable: Boolean = true,
    val batteryPercent: Int = 86,
    val batteryVoltage: Double = 13.4,
    val loadPercent: Int = 24,
    val backupMinutes: Int = 215,
    val bleAddress: String = "",
    val bleName: String = "",
    val bleConnected: Boolean = false
)

data class LogEntry(
    val time: String,
    val tag: String,
    val message: String,
    val isError: Boolean = false
)

data class ScannedBleDevice(
    val name: String,
    val address: String,
    val rssi: Int
)

data class SmartHomeState(
    val demoMode: Boolean = true,
    val light: WiproLightState = WiproLightState(),
    val fan: AtombergFanState = AtombergFanState(),
    val fridge: SamsungFridgeState = SamsungFridgeState(),
    val inverter: VGuardInverterState = VGuardInverterState(),
    val logs: List<LogEntry> = emptyList(),
    val scannedBleDevices: List<ScannedBleDevice> = emptyList(),
    val isScanningBle: Boolean = false
)

object SmartHomePrefs {
    private const val PREF_NAME = "smart_home_android_prefs_v1"
    private const val KEY_STATE = "state_json"

    fun load(context: Context): SmartHomeState {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_STATE, null) ?: return SmartHomeState()
        return try {
            val root = JSONObject(raw)
            val l = root.optJSONObject("light") ?: JSONObject()
            val f = root.optJSONObject("fan") ?: JSONObject()
            val r = root.optJSONObject("fridge") ?: JSONObject()
            val v = root.optJSONObject("inverter") ?: JSONObject()
            SmartHomeState(
                demoMode = root.optBoolean("demoMode", true),
                light = WiproLightState(
                    power = l.optBoolean("power", true),
                    brightness = l.optInt("brightness", 80),
                    colorTemp = l.optInt("colorTemp", 4000),
                    localIp = l.optString("localIp", ""),
                    tuyaDeviceId = l.optString("tuyaDeviceId", ""),
                    tuyaLocalKey = l.optString("tuyaLocalKey", ""),
                    dpsVersion = l.optString("dpsVersion", "v2")
                ),
                fan = AtombergFanState(
                    power = f.optBoolean("power", true),
                    speed = f.optInt("speed", 3),
                    led = f.optBoolean("led", false),
                    sleep = f.optBoolean("sleep", false),
                    timerCode = f.optInt("timerCode", 0),
                    apiKey = f.optString("apiKey", ""),
                    refreshToken = f.optString("refreshToken", ""),
                    deviceId = f.optString("deviceId", "")
                ),
                fridge = SamsungFridgeState(
                    power = r.optBoolean("power", true),
                    fridgeTempTarget = r.optInt("fridgeTempTarget", 3),
                    fridgeTempCurrent = r.optDouble("fridgeTempCurrent", 3.2),
                    freezerTempTarget = r.optInt("freezerTempTarget", -19),
                    freezerTempCurrent = r.optDouble("freezerTempCurrent", -18.8),
                    mode = r.optString("mode", "normal"),
                    powerCool = r.optBoolean("powerCool", false),
                    powerFreeze = r.optBoolean("powerFreeze", false),
                    aiEnergyMode = r.optBoolean("aiEnergyMode", true),
                    doorOpen = r.optBoolean("doorOpen", false),
                    stToken = r.optString("stToken", ""),
                    stDeviceId = r.optString("stDeviceId", "")
                ),
                inverter = VGuardInverterState(
                    power = v.optBoolean("power", true),
                    forceBackup = v.optBoolean("forceBackup", false),
                    mode = v.optString("mode", "ups"),
                    turboCharge = v.optBoolean("turboCharge", false),
                    buzzerMute = v.optBoolean("buzzerMute", false),
                    gridAvailable = v.optBoolean("gridAvailable", true),
                    batteryPercent = v.optInt("batteryPercent", 86),
                    batteryVoltage = v.optDouble("batteryVoltage", 13.4),
                    loadPercent = v.optInt("loadPercent", 24),
                    backupMinutes = v.optInt("backupMinutes", 215),
                    bleAddress = v.optString("bleAddress", ""),
                    bleName = v.optString("bleName", ""),
                    bleConnected = false
                )
            )
        } catch (_: Exception) {
            SmartHomeState()
        }
    }

    fun save(context: Context, state: SmartHomeState) {
        val root = JSONObject().apply {
            put("demoMode", state.demoMode)
            put("light", JSONObject().apply {
                put("power", state.light.power)
                put("brightness", state.light.brightness)
                put("colorTemp", state.light.colorTemp)
                put("localIp", state.light.localIp)
                put("tuyaDeviceId", state.light.tuyaDeviceId)
                put("tuyaLocalKey", state.light.tuyaLocalKey)
                put("dpsVersion", state.light.dpsVersion)
            })
            put("fan", JSONObject().apply {
                put("power", state.fan.power)
                put("speed", state.fan.speed)
                put("led", state.fan.led)
                put("sleep", state.fan.sleep)
                put("timerCode", state.fan.timerCode)
                put("apiKey", state.fan.apiKey)
                put("refreshToken", state.fan.refreshToken)
                put("deviceId", state.fan.deviceId)
            })
            put("fridge", JSONObject().apply {
                put("power", state.fridge.power)
                put("fridgeTempTarget", state.fridge.fridgeTempTarget)
                put("fridgeTempCurrent", state.fridge.fridgeTempCurrent)
                put("freezerTempTarget", state.fridge.freezerTempTarget)
                put("freezerTempCurrent", state.fridge.freezerTempCurrent)
                put("mode", state.fridge.mode)
                put("powerCool", state.fridge.powerCool)
                put("powerFreeze", state.fridge.powerFreeze)
                put("aiEnergyMode", state.fridge.aiEnergyMode)
                put("doorOpen", state.fridge.doorOpen)
                put("stToken", state.fridge.stToken)
                put("stDeviceId", state.fridge.stDeviceId)
            })
            put("inverter", JSONObject().apply {
                put("power", state.inverter.power)
                put("forceBackup", state.inverter.forceBackup)
                put("mode", state.inverter.mode)
                put("turboCharge", state.inverter.turboCharge)
                put("buzzerMute", state.inverter.buzzerMute)
                put("gridAvailable", state.inverter.gridAvailable)
                put("batteryPercent", state.inverter.batteryPercent)
                put("batteryVoltage", state.inverter.batteryVoltage)
                put("loadPercent", state.inverter.loadPercent)
                put("backupMinutes", state.inverter.backupMinutes)
                put("bleAddress", state.inverter.bleAddress)
                put("bleName", state.inverter.bleName)
            })
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STATE, root.toString())
            .apply()
    }
}
