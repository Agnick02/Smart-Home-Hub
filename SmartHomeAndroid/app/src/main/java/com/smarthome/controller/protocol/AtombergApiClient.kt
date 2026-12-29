package com.smarthome.controller.protocol

import com.smarthome.controller.model.AtombergFanState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Direct Phone-Only Client for Atomberg Aris Contour Smart Ceiling Fan.
 * Talks directly to the official Atomberg Developer API v2 (no PC bridge needed).
 */
object AtombergApiClient {
    private const val BASE_URL = "https://api.developer.atomberg-iot.com/v2"

    private var cachedKeyPair: Pair<String, String>? = null
    private var cachedAccessToken: String? = null
    private var tokenExpiresAtMs: Long = 0L

    private fun fetchAccessToken(apiKey: String, refreshToken: String): String {
        val now = System.currentTimeMillis()
        if (cachedKeyPair == (apiKey to refreshToken) && cachedAccessToken != null && tokenExpiresAtMs > now + 120_000) {
            return cachedAccessToken!!
        }

        val conn = (URL("$BASE_URL/get_access_token").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("x-api-key", apiKey)
            setRequestProperty("Authorization", "Bearer $refreshToken")
        }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        conn.disconnect()
        if (code !in 200..299) throw IllegalStateException("Atomberg auth HTTP $code: $text")

        val token = JSONObject(text).optJSONObject("message")?.optString("access_token").orEmpty()
        if (token.isEmpty()) throw IllegalStateException("Atomberg did not return access_token")

        cachedKeyPair = apiKey to refreshToken
        cachedAccessToken = token
        tokenExpiresAtMs = now + 23L * 3600L * 1000L
        return token
    }

    suspend fun fetchDevices(apiKey: String, refreshToken: String): Result<List<Pair<String, String>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = fetchAccessToken(apiKey.trim(), refreshToken.trim())
                val conn = (URL("$BASE_URL/get_list_of_devices").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("x-api-key", apiKey.trim())
                    setRequestProperty("Authorization", "Bearer $token")
                }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                conn.disconnect()
                if (code !in 200..299) throw IllegalStateException("HTTP $code: $text")

                val list = JSONObject(text).optJSONObject("message")?.optJSONArray("devices_list")
                buildList {
                    if (list != null) {
                        for (i in 0 until list.length()) {
                            val item = list.getJSONObject(i)
                            val id = item.optString("device_id")
                            val name = item.optString("name", item.optString("model", "Atomberg Fan"))
                            if (id.isNotEmpty()) add(id to name)
                        }
                    }
                }
            }
        }

    suspend fun sendCommand(fan: AtombergFanState, command: JSONObject): Result<String> =
        withContext(Dispatchers.IO) {
            val apiKey = fan.apiKey.trim()
            val refresh = fan.refreshToken.trim()
            val devId = fan.deviceId.trim()
            if (apiKey.isEmpty() || refresh.isEmpty() || devId.isEmpty()) {
                return@withContext Result.failure(
                    IllegalArgumentException("Enter Atomberg API Key, Refresh Token, and Device ID")
                )
            }
            runCatching {
                val token = fetchAccessToken(apiKey, refresh)
                val body = JSONObject().apply {
                    put("device_id", devId)
                    put("command", command)
                }.toString()

                val conn = (URL("$BASE_URL/send_command").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("x-api-key", apiKey)
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Content-Type", "application/json")
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                conn.disconnect()
                if (code !in 200..299) throw IllegalStateException("Atomberg HTTP $code: $text")
                "Atomberg sent $command"
            }
        }
}
