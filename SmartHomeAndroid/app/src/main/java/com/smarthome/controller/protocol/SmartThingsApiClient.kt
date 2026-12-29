package com.smarthome.controller.protocol

import com.smarthome.controller.model.SamsungFridgeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class FridgeLiveStatus(
    val coolerTemp: Double?,
    val coolerSetpoint: Int?,
    val freezerTemp: Double?,
    val freezerSetpoint: Int?,
    val doorOpen: Boolean?
)

/**
 * Direct Phone-Only Client for Samsung Bespoke 396L Fridge (Model RT41HG6A22S8HL).
 * Calls the official Samsung SmartThings REST API v1 directly from Android (no PC bridge needed).
 */
object SmartThingsApiClient {
    private const val BASE_URL = "https://api.smartthings.com/v1"

    suspend fun fetchDevices(token: String): Result<List<Pair<String, String>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL("$BASE_URL/devices").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("Authorization", "Bearer ${token.trim()}")
                    setRequestProperty("Accept", "application/json")
                }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                conn.disconnect()
                if (code !in 200..299) throw IllegalStateException("SmartThings HTTP $code: $text")

                val items = JSONObject(text).optJSONArray("items")
                buildList {
                    if (items != null) {
                        for (i in 0 until items.length()) {
                            val d = items.getJSONObject(i)
                            val id = d.optString("deviceId")
                            val label = d.optString("label", d.optString("name", "SmartThings Device"))
                            if (id.isNotEmpty()) add(id to label)
                        }
                    }
                }
            }
        }

    suspend fun fetchStatus(token: String, deviceId: String): Result<FridgeLiveStatus> =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL("$BASE_URL/devices/${deviceId.trim()}/status").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("Authorization", "Bearer ${token.trim()}")
                    setRequestProperty("Accept", "application/json")
                }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                conn.disconnect()
                if (code !in 200..299) throw IllegalStateException("SmartThings HTTP $code: $text")

                val comps = JSONObject(text).optJSONObject("components") ?: JSONObject()
                val cooler = comps.optJSONObject("cooler")
                val freezer = comps.optJSONObject("freezer")
                val main = comps.optJSONObject("main")

                val coolerTemp = cooler?.optJSONObject("temperatureMeasurement")?.optJSONObject("temperature")
                    ?.takeIf { !it.isNull("value") }?.optDouble("value")
                val coolerSet = cooler?.optJSONObject("thermostatCoolingSetpoint")?.optJSONObject("coolingSetpoint")
                    ?.takeIf { !it.isNull("value") }?.optInt("value")
                val freezerTemp = freezer?.optJSONObject("temperatureMeasurement")?.optJSONObject("temperature")
                    ?.takeIf { !it.isNull("value") }?.optDouble("value")
                val freezerSet = freezer?.optJSONObject("thermostatCoolingSetpoint")?.optJSONObject("coolingSetpoint")
                    ?.takeIf { !it.isNull("value") }?.optInt("value")
                val doorStr = main?.optJSONObject("contactSensor")?.optJSONObject("contact")?.optString("value")

                FridgeLiveStatus(
                    coolerTemp = coolerTemp,
                    coolerSetpoint = coolerSet,
                    freezerTemp = freezerTemp,
                    freezerSetpoint = freezerSet,
                    doorOpen = if (doorStr.isNullOrEmpty()) null else doorStr == "open"
                )
            }
        }

    suspend fun sendCommands(fridge: SamsungFridgeState, commands: JSONArray): Result<String> =
        withContext(Dispatchers.IO) {
            val token = fridge.stToken.trim()
            val devId = fridge.stDeviceId.trim()
            if (token.isEmpty() || devId.isEmpty()) {
                return@withContext Result.failure(
                    IllegalArgumentException("Enter SmartThings Personal Access Token and Device ID")
                )
            }
            runCatching {
                val body = JSONObject().apply { put("commands", commands) }.toString()
                val conn = (URL("$BASE_URL/devices/$devId/commands").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Content-Type", "application/json")
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                conn.disconnect()
                if (code !in 200..299) throw IllegalStateException("SmartThings HTTP $code: $text")
                "SmartThings sent ${commands.length()} command(s)"
            }
        }

    fun cmdSetTemp(component: String, tempC: Int): JSONObject = JSONObject().apply {
        put("component", component)
        put("capability", "thermostatCoolingSetpoint")
        put("command", "setCoolingSetpoint")
        put("arguments", JSONArray().put(tempC))
    }

    fun cmdRapidCooling(on: Boolean): JSONObject = JSONObject().apply {
        put("component", "main")
        put("capability", "refrigeration")
        put("command", "setRapidCooling")
        put("arguments", JSONArray().put(if (on) "on" else "off"))
    }

    fun cmdRapidFreezing(on: Boolean): JSONObject = JSONObject().apply {
        put("component", "main")
        put("capability", "refrigeration")
        put("command", "setRapidFreezing")
        put("arguments", JSONArray().put(if (on) "on" else "off"))
    }
}
