package com.ramesh.care.android.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.util.Log
import com.ramesh.care.core.ble.HealthDeviceKind
import com.ramesh.care.core.ble.HealthGattIds
import com.ramesh.care.core.ble.HealthGattParser
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Keeps the paired measuring devices connected while a visit is open and turns their
 * measurements into [DeviceReading]s.
 *
 * Connections use Android's auto-connect: measuring devices sleep between uses and wake up
 * advertising when a measurement finishes; the phone then connects by itself and the device
 * sends the result (and, for glucose meters, the last stored record on request).
 */
@SuppressLint("MissingPermission") // every entry point checks BlePermissions.granted first
class BleVitalsMonitor(context: Context) {

    private val context = context.applicationContext
    private val store = PairedDeviceStore(this.context)
    private val connections = mutableMapOf<String, Connection>()

    private val _devices = MutableStateFlow(store.all().map { DeviceStatus(it, ConnectionState.DISCONNECTED, null) })

    /** Every paired device with its connection state and last reading. */
    val devices: StateFlow<List<DeviceStatus>> = _devices.asStateFlow()

    private val _readings = MutableSharedFlow<DeviceReading>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Each measurement as it arrives. */
    val readings: SharedFlow<DeviceReading> = _readings.asSharedFlow()

    /** Connects to all paired devices. Does nothing without permission or with Bluetooth off. */
    @Synchronized
    fun start() {
        if (!BlePermissions.granted(context) || !BlePermissions.available(context)) return
        store.all().forEach { connect(it) }
    }

    /** Disconnects everything (e.g. when the visit ends or the app goes to the background). */
    @Synchronized
    fun stop() {
        connections.values.forEach { it.close() }
        connections.clear()
        _devices.update { list -> list.map { it.copy(state = ConnectionState.DISCONNECTED) } }
    }

    /**
     * Pairs [scanned] (Android shows its pairing dialog when the device asks for it), remembers it
     * and connects.
     */
    @Synchronized
    fun pair(scanned: ScannedDevice) {
        check(BlePermissions.granted(context)) { "Bluetooth permission missing" }
        val device = PairedDevice(scanned.address, scanned.name?.takeIf { it.isNotBlank() }, scanned.kind)
        val adapter = BlePermissions.adapter(context) ?: error("No Bluetooth")
        val remote = adapter.getRemoteDevice(scanned.address)
        if (remote.bondState == BluetoothDevice.BOND_NONE) remote.createBond()
        store.add(device)
        _devices.update { list -> list.filterNot { it.device.address == device.address } + DeviceStatus(device, ConnectionState.CONNECTING, null) }
        connect(device)
    }

    /** Forgets a device in this app (the Android pairing stays, as other apps may use it). */
    @Synchronized
    fun forget(address: String) {
        connections.remove(address)?.close()
        store.remove(address)
        _devices.update { list -> list.filterNot { it.device.address == address } }
    }

    private fun connect(device: PairedDevice) {
        if (connections.containsKey(device.address)) return
        val adapter = BlePermissions.adapter(context) ?: return
        val connection = Connection(device)
        connections[device.address] = connection
        setState(device.address, ConnectionState.CONNECTING)
        connection.open(adapter.getRemoteDevice(device.address))
    }

    private fun setState(address: String, state: ConnectionState, error: String? = null) {
        _devices.update { list -> list.map { if (it.device.address == address) it.copy(state = state, error = error) else it } }
    }

    private fun onReading(reading: DeviceReading) {
        _devices.update { list -> list.map { if (it.device.address == reading.address) it.copy(lastReading = reading) else it } }
        _readings.tryEmit(reading)
    }

    /** One device's GATT connection. GATT allows one operation at a time, hence the queue. */
    private inner class Connection(private val device: PairedDevice) : BluetoothGattCallback() {
        private var gatt: BluetoothGatt? = null
        private val queue = ArrayDeque<(BluetoothGatt) -> Boolean>()
        private var busy = false

        fun open(remote: BluetoothDevice) {
            gatt = remote.connectGatt(context, true, this, BluetoothDevice.TRANSPORT_LE)
        }

        fun close() {
            gatt?.let { runCatching { it.disconnect(); it.close() } }
            gatt = null
        }

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    setState(device.address, ConnectionState.CONNECTED)
                    g.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    synchronized(queue) { queue.clear(); busy = false }
                    // auto-connect keeps trying in the background; only report errors
                    setState(device.address, if (status == BluetoothGatt.GATT_SUCCESS) ConnectionState.DISCONNECTED else ConnectionState.CONNECTING)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                setState(device.address, ConnectionState.FAILED, "Services not found ($status)")
                return
            }
            val service = g.getService(uuid(device.kind.serviceUuid16))
            if (service == null) {
                setState(device.address, ConnectionState.FAILED, "No standard ${device.kind.englishName.lowercase()} profile")
                return
            }
            val wanted = when (device.kind) {
                HealthDeviceKind.PULSE_OXIMETER -> listOf(0x2A5E to true, HealthGattIds.PLX_CONTINUOUS to false)
                else -> listOf(device.kind.measurementUuid16 to device.kind.indicate)
            }
            wanted.forEach { (id, indicate) -> service.getCharacteristic(uuid(id))?.let { enqueueSubscribe(it, indicate) } }

            if (device.kind == HealthDeviceKind.GLUCOSE) {
                // Glucose meters send stored records only on request: ask for the newest one
                service.getCharacteristic(uuid(HealthGattIds.GLUCOSE_RACP))?.let { racp ->
                    enqueueSubscribe(racp, indicate = true)
                    enqueue { gg -> write(gg, racp, HealthGattIds.RACP_REPORT_LAST_RECORD) }
                }
            }
            runNext()
        }

        private fun enqueueSubscribe(c: BluetoothGattCharacteristic, indicate: Boolean) {
            enqueue { g ->
                g.setCharacteristicNotification(c, true)
                val cccd = c.getDescriptor(uuid(HealthGattIds.CCCD)) ?: return@enqueue false
                val value = if (indicate) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    run { cccd.value = value; g.writeDescriptor(cccd) }
                }
            }
        }

        private fun write(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(c, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                run { c.value = value; c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT; g.writeCharacteristic(c) }
            }

        private fun enqueue(op: (BluetoothGatt) -> Boolean) = synchronized(queue) { queue.addLast(op) }

        private fun runNext() {
            val g = gatt ?: return
            while (true) {
                val op = synchronized(queue) {
                    if (busy) return
                    queue.removeFirstOrNull()?.also { busy = true }
                } ?: return
                // An op that could not start never gets a callback: move on to the next one
                if (op(g)) return
                synchronized(queue) { busy = false }
            }
        }

        private fun opDone() {
            synchronized(queue) { busy = false }
            runNext()
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) Log.w(TAG, "${device.address}: enabling ${d.characteristic.uuid} failed ($status)")
            opDone()
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = opDone()

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = handle(c, value)

        @Deprecated("Called before Android 13 only")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) handle(c, c.value ?: return)
        }

        private fun handle(c: BluetoothGattCharacteristic, value: ByteArray) {
            val id = HealthDeviceKind.uuid16Of(c.uuid.toString()) ?: return
            if (id == HealthGattIds.GLUCOSE_RACP) return // only the "done" response
            val vitals = try {
                HealthGattParser.parse(id, value)
            } catch (e: HealthGattParser.MalformedMeasurement) {
                Log.w(TAG, "${device.address}: ${e.message}")
                return
            }
            if (vitals.isNotEmpty()) onReading(DeviceReading(device.address, device.kind, vitals, System.currentTimeMillis()))
        }
    }

    private companion object {
        const val TAG = "BleVitalsMonitor"
        fun uuid(id16: Int): UUID = UUID.fromString(HealthDeviceKind.uuidString(id16))
    }
}
