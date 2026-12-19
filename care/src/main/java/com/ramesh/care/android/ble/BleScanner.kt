package com.ramesh.care.android.ble

import android.annotation.SuppressLint
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import com.ramesh.care.core.ble.HealthDeviceKind
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.util.UUID

/**
 * Finds nearby devices that advertise a standard health service. Most measuring devices only
 * advertise while in pairing mode or right after a measurement, so the screen tells the nurse to
 * press the device's Bluetooth or start button.
 */
class BleScanner(private val context: Context) {

    /**
     * Scans until the collector stops. Each device is emitted again when its signal changes.
     * @throws IllegalStateException without permission, or when Bluetooth is off.
     */
    @SuppressLint("MissingPermission") // checked explicitly
    fun scan(): Flow<ScannedDevice> = callbackFlow {
        check(BlePermissions.granted(context)) { "Bluetooth-Berechtigung fehlt" }
        val scanner = BlePermissions.adapter(context)?.takeIf { it.isEnabled }?.bluetoothLeScanner
            ?: throw IllegalStateException("Bluetooth ist ausgeschaltet")

        val filters = HealthDeviceKind.entries.map { kind ->
            ScanFilter.Builder().setServiceUuid(ParcelUuid(UUID.fromString(HealthDeviceKind.uuidString(kind.serviceUuid16)))).build()
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val services = result.scanRecord?.serviceUuids.orEmpty()
                val kind = services.firstNotNullOfOrNull { HealthDeviceKind.uuid16Of(it.uuid.toString())?.let(HealthDeviceKind::fromService) }
                    ?: return
                trySend(ScannedDevice(result.device.address, result.scanRecord?.deviceName ?: result.device.name, kind, result.rssi))
            }

            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("Suche fehlgeschlagen (Fehler $errorCode)"))
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(filters, settings, callback)
        awaitClose { runCatching { scanner.stopScan(callback) } }
    }
}
