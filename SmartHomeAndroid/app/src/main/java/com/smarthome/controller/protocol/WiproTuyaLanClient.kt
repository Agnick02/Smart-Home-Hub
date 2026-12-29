package com.smarthome.controller.protocol

import android.content.Context
import android.net.wifi.WifiManager
import com.smarthome.controller.model.WiproLightState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class DiscoveredTuyaDevice(
    val ip: String,
    val deviceId: String,
    val version: String,
    val productKey: String
)

/**
 * Direct Phone-Only Local Wi-Fi Client for Wipro Next 20W Smart LED Batten (Model DS12000).
 * - Auto-discovers Local IP + Tuya Device ID via UDP 6666/6667 beacons on home Wi-Fi (no login needed).
 * - Optional 1-tap Local Key fetch from Tuya Cloud OpenAPI (India / EU / US / CN).
 * - Controls batten directly over local Wi-Fi TCP port 6668 (Tuya v3.3 AES-128-ECB + CRC32).
 */
object WiproTuyaLanClient {
    private const val TUYA_PORT = 6668
    private const val CMD_CONTROL = 0x07
    private const val TUYA_UDP_KEY_STRING = "yGAdlopoPVldABfn"
    private val seqCounter = AtomicInteger(1)

    fun buildDpsJson(light: WiproLightState): JSONObject {
        val brightPct = light.brightness.coerceIn(10, 100)
        val kelvin = light.colorTemp.coerceIn(2700, 6500)
        val tempRatio = (kelvin - 2700.0) / (6500.0 - 2700.0)
        return JSONObject().apply {
            if (light.dpsVersion == "v1") {
                put("1", light.power)
                put("2", "white")
                put("3", (25 + ((brightPct - 10) / 90.0) * 230).toInt())
                put("4", (tempRatio * 255).toInt())
            } else {
                put("20", light.power)
                put("21", "white")
                put("22", (10 + ((brightPct - 10) / 90.0) * 990).toInt())
                put("23", (tempRatio * 1000).toInt())
            }
        }
    }

    /**
     * Listens for Tuya/Wipro Wi-Fi UDP broadcast beacons on ports 6666 (plain) and 6667 (AES-ECB).
     * Automatically discovers your Wipro DS12000's Local IP and Tuya Device ID with zero login.
     */
    suspend fun scanLocalTuyaDevices(
        context: Context,
        timeoutMs: Long = 6500L
    ): Result<List<DiscoveredTuyaDevice>> = withContext(Dispatchers.IO) {
        val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiMgr?.createMulticastLock("SmartHomeTuyaScan")?.apply {
            setReferenceCounted(true)
            runCatching { acquire() }
        }
        try {
            val found = linkedMapOf<String, DiscoveredTuyaDevice>()
            coroutineScope {
                val job6667 = async { listenUdpPort(6667, encrypted = true, timeoutMs = timeoutMs) }
                val job6666 = async { listenUdpPort(6666, encrypted = false, timeoutMs = timeoutMs) }
                for (dev in job6667.await() + job6666.await()) {
                    found[dev.deviceId] = dev
                }
            }
            Result.success(found.values.toList())
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }
        }
    }

    private fun listenUdpPort(port: Int, encrypted: Boolean, timeoutMs: Long): List<DiscoveredTuyaDevice> {
        val results = linkedMapOf<String, DiscoveredTuyaDevice>()
        val deadline = System.currentTimeMillis() + timeoutMs
        val udpKey = MessageDigest.getInstance("MD5").digest(TUYA_UDP_KEY_STRING.toByteArray(Charsets.US_ASCII))

        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(port))
                soTimeout = 1000
            }
            val buf = ByteArray(1024)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(packet)
                    val raw = packet.data.copyOf(packet.length)
                    val jsonText = parseTuyaUdpBroadcast(raw, encrypted, udpKey) ?: continue
                    val obj = JSONObject(jsonText)
                    val ip = obj.optString("ip", packet.address?.hostAddress.orEmpty())
                    val gwId = obj.optString("gwId")
                    if (ip.isNotEmpty() && gwId.isNotEmpty()) {
                        results[gwId] = DiscoveredTuyaDevice(
                            ip = ip,
                            deviceId = gwId,
                            version = obj.optString("version", "3.3"),
                            productKey = obj.optString("productKey", "")
                        )
                    }
                } catch (_: SocketTimeoutException) {
                    // Continue until deadline
                } catch (_: Exception) {
                    // Ignore non-Tuya UDP chatter
                }
            }
        } catch (_: Exception) {
            // Port busy or permission denied
        } finally {
            runCatching { socket?.close() }
        }
        return results.values.toList()
    }

    private fun parseTuyaUdpBroadcast(raw: ByteArray, encrypted: Boolean, udpKey: ByteArray): String? {
        // Standard Tuya UDP frame: 16-byte header (00 00 55 AA ...) + payload + 8-byte CRC/footer (00 00 AA 55)
        if (raw.size < 28) return null
        val prefix = ByteBuffer.wrap(raw, 0, 4).int
        if (prefix != 0x000055AA) return null
        val payloadEnd = raw.size - 8
        if (payloadEnd <= 16) return null
        val payloadBytes = raw.copyOfRange(16, payloadEnd)

        val decoded = if (encrypted) {
            runCatching {
                val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(udpKey, "AES"))
                String(cipher.doFinal(payloadBytes), Charsets.UTF_8)
            }.getOrNull()
        } else {
            String(payloadBytes, Charsets.UTF_8)
        } ?: return null

        val start = decoded.indexOf('{')
        val end = decoded.lastIndexOf('}')
        return if (start >= 0 && end > start) decoded.substring(start, end + 1) else null
    }

    /**
     * Optional helper: fetches your Wipro batten's 16-char Tuya Local Key automatically from Tuya Cloud OpenAPI
     * using your free iot.tuya.com Access ID & Access Secret + the auto-discovered Device ID.
     */
    suspend fun fetchLocalKeyFromTuyaCloud(
        regionBaseUrl: String,
        accessId: String,
        accessSecret: String,
        deviceId: String
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        val cid = accessId.trim()
        val secret = accessSecret.trim()
        val devId = deviceId.trim()
        if (cid.isEmpty() || secret.isEmpty() || devId.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter Device ID (via Scan Wi-Fi), Tuya Access ID, and Access Secret")
            )
        }
        runCatching {
            val base = regionBaseUrl.trimEnd('/')
            // 1. Get Tuya Cloud access token
            val tokenPath = "/v1.0/token?grant_type=1"
            val tokenResp = tuyaSignedGet(base, tokenPath, cid, secret, accessToken = null)
            val tokenObj = JSONObject(tokenResp)
            if (!tokenObj.optBoolean("success", false)) {
                throw IllegalStateException("Tuya token error: ${tokenObj.optString("msg", tokenResp)}")
            }
            val accessToken = tokenObj.getJSONObject("result").getString("access_token")

            // 2. Fetch device info including local_key
            val devPath = "/v1.0/devices/$devId"
            val devResp = tuyaSignedGet(base, devPath, cid, secret, accessToken = accessToken)
            val devObj = JSONObject(devResp)
            if (!devObj.optBoolean("success", false)) {
                throw IllegalStateException("Tuya device error: ${devObj.optString("msg", devResp)}")
            }
            val result = devObj.getJSONObject("result")
            val localKey = result.optString("local_key")
            val name = result.optString("name", "Wipro DS12000")
            if (localKey.isEmpty()) {
                throw IllegalStateException("No local_key returned for $devId (check data center region)")
            }
            localKey to name
        }
    }

    private fun tuyaSignedGet(
        baseUrl: String,
        pathWithQuery: String,
        clientId: String,
        secret: String,
        accessToken: String?
    ): String {
        val t = System.currentTimeMillis().toString()
        val emptySha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        val stringToSign = "GET\n$emptySha256\n\n$pathWithQuery"
        val payload = if (accessToken == null) {
            clientId + t + stringToSign
        } else {
            clientId + accessToken + t + stringToSign
        }
        val sign = hmacSha256Upper(secret, payload)

        val conn = (URL("$baseUrl$pathWithQuery").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("client_id", clientId)
            setRequestProperty("t", t)
            setRequestProperty("sign", sign)
            setRequestProperty("sign_method", "HMAC-SHA256")
            if (accessToken != null) {
                setRequestProperty("access_token", accessToken)
            }
        }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        conn.disconnect()
        if (code !in 200..299) throw IllegalStateException("HTTP $code: $text")
        return text
    }

    private fun hmacSha256Upper(secret: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8)).joinToString("") { "%02X".format(it) }
    }

    suspend fun sendLightState(light: WiproLightState): Result<String> = withContext(Dispatchers.IO) {
        val ip = light.localIp.trim()
        val devId = light.tuyaDeviceId.trim()
        val localKey = light.tuyaLocalKey.trim()
        if (ip.isEmpty() || devId.isEmpty() || localKey.length != 16) {
            return@withContext Result.failure(
                IllegalArgumentException("Tap Scan Wi-Fi for IP/ID and enter the 16-character Tuya Local Key")
            )
        }

        runCatching {
            val dps = buildDpsJson(light)
            val payloadJson = JSONObject().apply {
                put("devId", devId)
                put("uid", devId)
                put("t", (System.currentTimeMillis() / 1000L).toString())
                put("dps", dps)
            }.toString()

            val packet = buildTuyaV33Packet(payloadJson, localKey)
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, TUYA_PORT), 3500)
                socket.soTimeout = 3000
                socket.getOutputStream().write(packet)
                socket.getOutputStream().flush()
                val buf = ByteArray(256)
                runCatching { socket.getInputStream().read(buf) }
            }
            "Sent Tuya LAN DPS $dps to $ip:6668"
        }
    }

    private fun buildTuyaV33Packet(jsonPayload: String, localKey: String): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(localKey.toByteArray(Charsets.UTF_8), "AES"))
        val encrypted = cipher.doFinal(jsonPayload.toByteArray(Charsets.UTF_8))

        val body = ByteArrayOutputStream().apply {
            write("3.3".toByteArray(Charsets.US_ASCII))
            write(ByteArray(12))
            write(encrypted)
        }.toByteArray()

        val seq = seqCounter.getAndIncrement()
        val header = ByteBuffer.allocate(16).apply {
            putInt(0x000055AA)
            putInt(seq)
            putInt(CMD_CONTROL)
            putInt(body.size + 8)
        }.array()

        val crc = CRC32().apply {
            update(header)
            update(body)
        }.value.toInt()

        return ByteBuffer.allocate(header.size + body.size + 8).apply {
            put(header)
            put(body)
            putInt(crc)
            putInt(0x0000AA55)
        }.array()
    }
}
