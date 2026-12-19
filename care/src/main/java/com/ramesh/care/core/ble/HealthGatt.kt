package com.ramesh.care.core.ble

import com.ramesh.care.core.i18n.Language

import com.ramesh.care.core.report.ValueSource
import com.ramesh.care.core.report.VitalSign
import com.ramesh.care.core.report.VitalType
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Bluetooth SIG health device profiles the app reads. Any device that implements one of these
 * standard services works, whatever the brand; devices with their own protocol need a vendor
 * adapter (not included).
 *
 * @property serviceUuid16 Assigned number of the GATT service (advertised by the device).
 * @property measurementUuid16 Characteristic that delivers measurements.
 * @property indicate True if the characteristic uses indications (acknowledged), else notifications.
 */
enum class HealthDeviceKind(
    val serviceUuid16: Int,
    val measurementUuid16: Int,
    val indicate: Boolean,
    val germanName: String,
    val englishName: String,
) {
    fun displayName(language: Language): String = if (language == Language.DE) germanName else englishName

    BLOOD_PRESSURE(0x1810, 0x2A35, indicate = true, germanName = "Blutdruckmessgerät", englishName = "Blood pressure monitor"),
    THERMOMETER(0x1809, 0x2A1C, indicate = true, germanName = "Fieberthermometer", englishName = "Thermometer"),
    GLUCOSE(0x1808, 0x2A18, indicate = false, germanName = "Blutzuckermessgerät", englishName = "Blood glucose meter"),
    PULSE_OXIMETER(0x1822, 0x2A5E, indicate = true, germanName = "Pulsoximeter", englishName = "Pulse oximeter"),
    WEIGHT_SCALE(0x181D, 0x2A9D, indicate = true, germanName = "Waage", englishName = "Scale");

    companion object {
        fun fromService(uuid16: Int): HealthDeviceKind? = entries.firstOrNull { it.serviceUuid16 == uuid16 }

        /** Full 128-bit form of a 16-bit Bluetooth SIG number. */
        fun uuidString(uuid16: Int): String = "0000%04x-0000-1000-8000-00805f9b34fb".format(uuid16)

        /** The 16-bit number inside a SIG base UUID, or null for vendor UUIDs. */
        fun uuid16Of(uuid: String): Int? {
            val u = uuid.lowercase()
            if (!u.startsWith("0000") || !u.endsWith("-0000-1000-8000-00805f9b34fb")) return null
            return u.substring(4, 8).toIntOrNull(16)
        }
    }
}

/** Extra GATT numbers needed beyond the measurement characteristics. */
object HealthGattIds {
    const val CCCD = 0x2902
    const val PLX_CONTINUOUS = 0x2A5F
    const val GLUCOSE_RACP = 0x2A52

    /** Record Access Control Point: "report stored records", operator "last record". */
    val RACP_REPORT_LAST_RECORD = byteArrayOf(0x01, 0x06)
}

/**
 * Parses measurements of the standard Bluetooth health profiles (Bluetooth SIG GATT
 * specification supplement) into [VitalSign]s with [ValueSource.DEVICE].
 *
 * Units are converted to what the report uses: mmHg, °C, mg/dl or mmol/l, kg. Special values
 * (NaN, "not at this resolution") are dropped rather than reported as numbers.
 */
object HealthGattParser {

    class MalformedMeasurement(message: String) : IllegalArgumentException(message)

    fun parse(characteristicUuid16: Int, data: ByteArray): List<VitalSign> = when (characteristicUuid16) {
        0x2A35 -> bloodPressure(data)
        0x2A1C -> temperature(data)
        0x2A18 -> glucose(data)
        0x2A5E -> plxSpotCheck(data)
        HealthGattIds.PLX_CONTINUOUS -> plxContinuous(data)
        0x2A9D -> weight(data)
        else -> emptyList()
    }

    /** Blood Pressure Measurement (0x2A35): systolic, diastolic, optional pulse rate. */
    fun bloodPressure(data: ByteArray): List<VitalSign> {
        val r = Reader(data)
        val flags = r.u8()
        val kPa = flags and 0x01 != 0
        val sys = r.sfloat()
        val dia = r.sfloat()
        r.sfloat() // mean arterial pressure
        if (flags and 0x02 != 0) r.skip(7) // time stamp
        val pulse = if (flags and 0x04 != 0) r.sfloat() else null
        val out = mutableListOf<VitalSign>()
        if (sys != null && dia != null) {
            val f = if (kPa) KPA_TO_MMHG else 1.0
            out += VitalSign(VitalType.BLOOD_PRESSURE, round(sys * f, 0), round(dia * f, 0), "mmHg", ValueSource.DEVICE)
        }
        pulse?.let { out += VitalSign(VitalType.PULSE, round(it, 0), unit = "/min", source = ValueSource.DEVICE) }
        return out
    }

    /** Temperature Measurement (0x2A1C). Fahrenheit is converted to Celsius. */
    fun temperature(data: ByteArray): List<VitalSign> {
        val r = Reader(data)
        val flags = r.u8()
        val value = r.float32() ?: return emptyList()
        val celsius = if (flags and 0x01 != 0) (value - 32) * 5 / 9 else value
        return listOf(VitalSign(VitalType.TEMPERATURE, round(celsius, 1), unit = "°C", source = ValueSource.DEVICE))
    }

    /** Glucose Measurement (0x2A18): concentration in kg/L (→ mg/dl) or mol/L (→ mmol/l). */
    fun glucose(data: ByteArray): List<VitalSign> {
        val r = Reader(data)
        val flags = r.u8()
        r.skip(2) // sequence number
        r.skip(7) // base time
        if (flags and 0x01 != 0) r.skip(2) // time offset
        if (flags and 0x02 == 0) return emptyList() // no concentration in this record
        val c = r.sfloat() ?: return emptyList()
        return if (flags and 0x04 != 0) {
            listOf(VitalSign(VitalType.BLOOD_GLUCOSE, round(c * 1000, 1), unit = "mmol/l", source = ValueSource.DEVICE))
        } else {
            listOf(VitalSign(VitalType.BLOOD_GLUCOSE, round(c * 100_000, 0), unit = "mg/dl", source = ValueSource.DEVICE))
        }
    }

    /** PLX Spot-check Measurement (0x2A5E): SpO2 and pulse rate. */
    fun plxSpotCheck(data: ByteArray): List<VitalSign> = plx(data)

    /** PLX Continuous Measurement (0x2A5F): normal SpO2 and pulse rate come first. */
    fun plxContinuous(data: ByteArray): List<VitalSign> = plx(data)

    private fun plx(data: ByteArray): List<VitalSign> {
        val r = Reader(data)
        r.u8() // flags: what follows the first two values is not needed
        val spo2 = r.sfloat()
        val pr = r.sfloat()
        return listOfNotNull(
            spo2?.let { VitalSign(VitalType.OXYGEN_SATURATION, round(it, 0), unit = "%", source = ValueSource.DEVICE) },
            pr?.let { VitalSign(VitalType.PULSE, round(it, 0), unit = "/min", source = ValueSource.DEVICE) },
        )
    }

    /** Weight Measurement (0x2A9D): 0.005 kg or 0.01 lb resolution. */
    fun weight(data: ByteArray): List<VitalSign> {
        val r = Reader(data)
        val flags = r.u8()
        val raw = r.u16()
        if (raw == 0xFFFF) return emptyList() // measurement unsuccessful
        val kg = if (flags and 0x01 != 0) raw * 0.01 * LB_TO_KG else raw * 0.005
        return listOf(VitalSign(VitalType.WEIGHT, round(kg, 1), unit = "kg", source = ValueSource.DEVICE))
    }

    /** IEEE 11073 16-bit SFLOAT: 4-bit exponent, 12-bit mantissa (both signed). Null for special values. */
    fun sfloat(raw: Int): Double? {
        val v = raw and 0xFFFF
        if (v in SFLOAT_SPECIAL) return null
        var mantissa = v and 0x0FFF
        if (mantissa >= 0x0800) mantissa -= 0x1000
        var exponent = v shr 12
        if (exponent >= 0x8) exponent -= 0x10
        return mantissa * 10.0.pow(exponent)
    }

    /** IEEE 11073 32-bit FLOAT: 8-bit exponent, 24-bit mantissa (both signed). Null for special values. */
    fun float32(raw: Long): Double? {
        val v = raw and 0xFFFFFFFFL
        var mantissa = (v and 0xFFFFFF).toInt()
        if (mantissa in FLOAT_SPECIAL) return null
        if (mantissa >= 0x800000) mantissa -= 0x1000000
        val exponent = (v shr 24).toInt().toByte().toInt()
        return mantissa * 10.0.pow(exponent)
    }

    private val SFLOAT_SPECIAL = setOf(0x07FF, 0x0800, 0x07FE, 0x0802, 0x0801)
    private val FLOAT_SPECIAL = setOf(0x7FFFFF, 0x800000, 0x7FFFFE, 0x800002, 0x800001)
    private const val KPA_TO_MMHG = 7.50062
    private const val LB_TO_KG = 0.45359237

    private fun round(v: Double, decimals: Int): Double {
        val f = 10.0.pow(decimals)
        return (v * f).roundToLong() / f
    }

    /** Little-endian reader that reports truncated data clearly. */
    private class Reader(private val data: ByteArray) {
        private var pos = 0
        private fun need(n: Int) {
            if (pos + n > data.size) throw MalformedMeasurement("Measurement too short: need ${pos + n} bytes, got ${data.size}")
        }
        fun u8(): Int { need(1); return data[pos++].toInt() and 0xFF }
        fun u16(): Int { need(2); val v = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8); pos += 2; return v }
        fun skip(n: Int) { need(n); pos += n }
        fun sfloat(): Double? = sfloat(u16())
        fun float32(): Double? {
            need(4)
            var v = 0L
            for (i in 0 until 4) v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
            pos += 4
            return float32(v)
        }
    }
}

/**
 * Puts device readings into a report. A device value replaces a spoken value of the same kind
 * (measured beats remembered), the latest reading of a kind wins, and a value the nurse typed by
 * hand is never overwritten.
 */
object VitalsMerger {
    fun merge(vitals: List<VitalSign>, deviceReadings: List<VitalSign>): List<VitalSign> {
        val latest = deviceReadings.filter { it.source == ValueSource.DEVICE }.associateBy { it.type } // last one wins
        val manualTypes = vitals.filter { it.source == ValueSource.MANUAL }.map { it.type }.toSet()
        val kept = vitals.filterNot { it.source != ValueSource.MANUAL && it.type in latest.keys && it.type !in manualTypes }
        val added = latest.values.filter { it.type !in manualTypes }
        return kept + added.sortedBy { it.type.ordinal }
    }
}
