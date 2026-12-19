package com.ramesh.care.android.ble

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.ramesh.care.core.ble.HealthDeviceKind
import com.ramesh.care.core.i18n.Language
import com.ramesh.care.core.report.VitalSign

/** Runtime permissions Bluetooth needs on this Android version. */
object BlePermissions {
    val required: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun granted(context: Context): Boolean =
        required.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun adapter(context: Context): BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    /** True when the phone has Bluetooth LE and it is switched on. */
    fun available(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) && adapter(context)?.isEnabled == true
}

/** A device found while scanning. [rssi] is the signal strength in dBm (closer to 0 = nearer). */
data class ScannedDevice(val address: String, val name: String?, val kind: HealthDeviceKind, val rssi: Int) {
    /** The device's own name, or its kind when it advertises none. */
    fun displayName(language: Language): String = name?.takeIf { it.isNotBlank() } ?: kind.displayName(language)

    /** Signal strength in three steps, for the list. */
    val signal: Signal get() = when {
        rssi >= -60 -> Signal.STRONG
        rssi >= -80 -> Signal.MEDIUM
        else -> Signal.WEAK
    }

    enum class Signal { STRONG, MEDIUM, WEAK }
}

/** A device the nurse paired with the app. [name] is the device's own name, if it has one. */
data class PairedDevice(val address: String, val name: String?, val kind: HealthDeviceKind) {
    fun displayName(language: Language): String = name?.takeIf { it.isNotBlank() } ?: kind.displayName(language)
}

/** Measurements one device sent, with when they arrived (phone clock). */
data class DeviceReading(val address: String, val kind: HealthDeviceKind, val vitals: List<VitalSign>, val receivedAtMillis: Long)

enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED, FAILED }

/** What the devices screen shows for one paired device. */
data class DeviceStatus(val device: PairedDevice, val state: ConnectionState, val lastReading: DeviceReading?, val error: String? = null)

/** Paired devices, kept in the app's private preferences. */
class PairedDeviceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("care_ble_devices", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val listType = object : TypeToken<List<Stored>>() {}.type

    private class Stored(val address: String? = null, val name: String? = null, val kind: String? = null)

    fun all(): List<PairedDevice> {
        val stored: List<Stored> = runCatching { gson.fromJson<List<Stored>>(prefs.getString(KEY, "[]"), listType) }.getOrNull().orEmpty()
        return stored.mapNotNull { s ->
            val kind = HealthDeviceKind.entries.firstOrNull { it.name == s.kind } ?: return@mapNotNull null
            PairedDevice(s.address ?: return@mapNotNull null, s.name, kind)
        }
    }

    fun add(device: PairedDevice) = save(all().filterNot { it.address == device.address } + device)

    fun remove(address: String) = save(all().filterNot { it.address == address })

    private fun save(devices: List<PairedDevice>) {
        prefs.edit().putString(KEY, gson.toJson(devices.map { Stored(it.address, it.name, it.kind.name) })).apply()
    }

    private companion object {
        const val KEY = "devices"
    }
}
