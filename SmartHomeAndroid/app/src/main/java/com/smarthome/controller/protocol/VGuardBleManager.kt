package com.smarthome.controller.protocol

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Build
import com.smarthome.controller.model.ScannedBleDevice
import java.util.UUID

/**
 * Direct Phone-Only Native Android BLE Manager for V-Guard Smart Pro 1200 Inverter.
 * Works 100% offline with zero PC and zero internet!
 *
 * Service UUID: 0003cdd0-0000-1000-8000-00805f9b0131
 * RX (Write):   0003cdd1-0000-1000-8000-00805f9b0131
 * TX (Notify):  0003cdd2-0000-1000-8000-00805f9b0131
 * 8-Byte Frame: [0xFF, VALUE_LOW, VALUE_HIGH, REGISTER, 0x0C, 0x00, 0xFF, 0xFF]
 */
@SuppressLint("MissingPermission")
class VGuardBleManager(
    private val context: Context,
    private val onConnectionChanged: (connected: Boolean, deviceName: String) -> Unit,
    private val onTelemetryHex: (hex: String) -> Unit,
    private val onScanDeviceFound: (ScannedBleDevice) -> Unit,
    private val onLog: (msg: String, isError: Boolean) -> Unit
) {
    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("0003cdd0-0000-1000-8000-00805f9b0131")
        val RX_WRITE_UUID: UUID = UUID.fromString("0003cdd1-0000-1000-8000-00805f9b0131")
        val TX_NOTIFY_UUID: UUID = UUID.fromString("0003cdd2-0000-1000-8000-00805f9b0131")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b0131")

        const val REG_OUTPUT_POWER = 0x16
        const val REG_MODE = 0x17
        const val REG_TURBO_CHARGE = 0x18
        const val REG_BUZZER_MUTE = 0x19
        const val REG_MAINS_GRID = 0x2E

        fun buildFrame(registerByte: Int, value: Int): ByteArray = byteArrayOf(
            0xFF.toByte(),
            (value and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte(),
            (registerByte and 0xFF).toByte(),
            0x0C.toByte(),
            0x00.toByte(),
            0xFF.toByte(),
            0xFF.toByte()
        )

        fun toHex(bytes: ByteArray): String =
            bytes.joinToString(" ") { "%02X".format(it) }
    }

    private val adapter: BluetoothAdapter?
        get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private var gatt: BluetoothGatt? = null
    private var rxChar: BluetoothGattCharacteristic? = null
    private var scanCallback: ScanCallback? = null

    fun startScan(autoConnectVGuard: Boolean = false) {
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            onLog("Bluetooth is OFF or unavailable on this tablet.", true)
            return
        }
        stopScan()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                val name = dev.name ?: result.scanRecord?.deviceName ?: "BLE Device"
                val hasVGuardUuid = result.scanRecord?.serviceUuids?.any { it.uuid == SERVICE_UUID } == true
                val matchesVGuardName = name.contains("VG", ignoreCase = true) ||
                    name.contains("V-GUARD", ignoreCase = true) ||
                    name.contains("SMARTPRO", ignoreCase = true) ||
                    name.contains("DUPS", ignoreCase = true)
                onScanDeviceFound(ScannedBleDevice(name = name, address = dev.address, rssi = result.rssi))
                if (autoConnectVGuard && (hasVGuardUuid || matchesVGuardName)) {
                    onLog("Auto-detected V-Guard inverter: $name (${dev.address})", false)
                    connect(dev.address)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                onLog("BLE scan failed (code $errorCode)", true)
            }
        }
        scanCallback = cb
        scanner.startScan(cb)
        onLog(
            if (autoConnectVGuard) "Auto-scanning BLE for V-Guard Smart Pro 1200..."
            else "Scanning nearby BLE devices for V-Guard Smart Pro 1200...",
            false
        )
    }

    fun stopScan() {
        scanCallback?.let { cb ->
            runCatching { adapter?.bluetoothLeScanner?.stopScan(cb) }
        }
        scanCallback = null
    }

    fun connect(address: String) {
        stopScan()
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled) {
            onLog("Turn on Bluetooth to connect V-Guard Smart Pro 1200.", true)
            return
        }
        disconnect()
        val device = btAdapter.getRemoteDevice(address)
        onLog("Connecting to ${device.name ?: address}...", false)
        gatt = device.connectGatt(context, false, gattCallback)
    }

    fun disconnect() {
        rxChar = null
        gatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        gatt = null
    }

    fun sendRegister(registerByte: Int, value: Int): Boolean {
        val g = gatt
        val ch = rxChar
        val frame = buildFrame(registerByte, value)
        if (g == null || ch == null) {
            onLog("V-Guard BLE not connected yet (frame ${toHex(frame)})", true)
            return false
        }
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val writeType = if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }
            g.writeCharacteristic(ch, frame, writeType) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            ch.value = frame
            @Suppress("DEPRECATION")
            g.writeCharacteristic(ch)
        }
        onLog("V-Guard BLE TX [${toHex(frame)}] → ${if (ok) "OK" else "FAILED"}", !ok)
        return ok
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            val devName = g.device?.name ?: g.device?.address ?: "V-Guard"
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                onLog("Connected to $devName, discovering GATT services...", false)
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                rxChar = null
                onConnectionChanged(false, devName)
                onLog("Disconnected from $devName", true)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val devName = g.device?.name ?: g.device?.address ?: "V-Guard"
            val svc = g.getService(SERVICE_UUID)
            if (svc != null) {
                rxChar = svc.getCharacteristic(RX_WRITE_UUID)
                val tx = svc.getCharacteristic(TX_NOTIFY_UUID)
                if (tx != null) enableNotifications(g, tx)
                onConnectionChanged(true, devName)
                onLog("V-Guard GATT ready (0003cdd0/cdd1/cdd2)", false)
            } else {
                // Fallback: find first writable characteristic
                for (s in g.services) {
                    for (c in s.characteristics) {
                        val writable = (c.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0
                        if (rxChar == null && writable) rxChar = c
                    }
                }
                onConnectionChanged(true, devName)
                onLog("Connected to $devName (fallback GATT characteristic)", false)
            }
        }

        @Deprecated("Legacy BLE callback for API < 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val bytes = characteristic.value ?: return
            onTelemetryHex(toHex(bytes))
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            onTelemetryHex(toHex(value))
        }
    }

    private fun enableNotifications(g: BluetoothGatt, tx: BluetoothGattCharacteristic) {
        g.setCharacteristicNotification(tx, true)
        val desc = tx.getDescriptor(CCCD_UUID) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(desc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        } else {
            @Suppress("DEPRECATION")
            desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            g.writeDescriptor(desc)
        }
    }
}
