package com.smarthome.controller.protocol

import com.smarthome.controller.model.WiproLightState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Direct Phone-Only Local Wi-Fi Client for Wipro Next 20W Smart LED Batten (Model DS12000).
 * Speaks Tuya Local LAN Protocol v3.3 over TCP port 6668 with AES-128-ECB + CRC32.
 * Works 100% offline on your home Wi-Fi with zero PC and zero cloud required.
 */
object WiproTuyaLanClient {
    private const val TUYA_PORT = 6668
    private const val CMD_CONTROL = 0x07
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

    suspend fun sendLightState(light: WiproLightState): Result<String> = withContext(Dispatchers.IO) {
        val ip = light.localIp.trim()
        val devId = light.tuyaDeviceId.trim()
        val localKey = light.tuyaLocalKey.trim()
        if (ip.isEmpty() || devId.isEmpty() || localKey.length != 16) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter Wipro IP, Device ID, and 16-character Tuya Local Key")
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
                // Drain acknowledgement if present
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

        // Tuya v3.3 header prefix ("3.3" + 12 zero bytes) before encrypted payload for CMD_CONTROL
        val body = ByteArrayOutputStream().apply {
            write("3.3".toByteArray(Charsets.US_ASCII))
            write(ByteArray(12))
            write(encrypted)
        }.toByteArray()

        val seq = seqCounter.getAndIncrement()
        val header = ByteBuffer.allocate(16).apply {
            putInt(0x000055AA) // Prefix
            putInt(seq)        // Sequence
            putInt(CMD_CONTROL) // Command 0x07
            putInt(body.size + 8) // Payload length + CRC (4) + Suffix (4)
        }.array()

        val crc = CRC32().apply {
            update(header)
            update(body)
        }.value.toInt()

        return ByteBuffer.allocate(header.size + body.size + 8).apply {
            put(header)
            put(body)
            putInt(crc)
            putInt(0x0000AA55) // Suffix
        }.array()
    }
}
