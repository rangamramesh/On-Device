package com.ramesh.care.core.ble

import com.ramesh.care.core.report.ValueSource
import com.ramesh.care.core.report.VitalSign
import com.ramesh.care.core.report.VitalType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class HealthGattTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    /** SFLOAT with exponent 0, little-endian. */
    private fun sf(value: Int) = intArrayOf(value and 0xFF, (value shr 8) and 0x0F)

    @Test fun `sfloat and float decoding incl special values`() {
        assertEquals(120.0, HealthGattParser.sfloat(0x0078)!!, 0.0)
        assertEquals(36.8, HealthGattParser.sfloat(0xF170)!!, 1e-9) // 368 * 10^-1
        assertEquals(-1.0, HealthGattParser.sfloat(0x0FFF)!!, 0.0)
        assertNull(HealthGattParser.sfloat(0x07FF)) // NaN
        assertNull(HealthGattParser.sfloat(0x0800)) // NRes
        assertEquals(37.2, HealthGattParser.float32(0xFF000174)!!, 1e-9) // 372 * 10^-1
        assertNull(HealthGattParser.float32(0x007FFFFF))
    }

    @Test fun `blood pressure with pulse, mmHg`() {
        val data = bytes(0x04, *sf(142), *sf(88), *sf(106), *sf(72))
        val v = HealthGattParser.parse(0x2A35, data)
        assertEquals(VitalSign(VitalType.BLOOD_PRESSURE, 142.0, 88.0, "mmHg", ValueSource.DEVICE), v[0])
        assertEquals(VitalSign(VitalType.PULSE, 72.0, null, "/min", ValueSource.DEVICE), v[1])
    }

    @Test fun `blood pressure in kPa with time stamp is converted`() {
        // flags: kPa + time stamp; 18.9 kPa / 11.7 kPa (exponent -1)
        val data = bytes(0x03, 0xBD, 0xF0, 0x75, 0xF0, 0x00, 0x00, 0xE9, 0x07, 12, 19, 10, 30, 0)
        val bp = HealthGattParser.bloodPressure(data).single()
        assertEquals(142.0, bp.value, 0.0)
        assertEquals(88.0, bp.secondaryValue!!, 0.0)
    }

    @Test fun `temperature in Fahrenheit becomes Celsius`() {
        val f = HealthGattParser.temperature(bytes(0x01, 0x9C, 0x03, 0x00, 0xFF)) // 0x039C = 924 → 92.4 °F
        assertEquals(33.6, f.single().value, 0.05)
        val c = HealthGattParser.temperature(bytes(0x00, 0x74, 0x01, 0x00, 0xFF))
        assertEquals(37.2, c.single().value, 1e-9)
    }

    @Test fun `glucose in kg per litre and mol per litre`() {
        // flags: concentration present; seq; base time; 0.00186 kg/L = 186 * 10^-5 → SFLOAT exp -5 (0xB)
        val mg = HealthGattParser.glucose(bytes(0x02, 1, 0, 0xE9, 0x07, 12, 19, 10, 30, 0, 0xBA, 0xB0, 0x11))
        assertEquals(VitalSign(VitalType.BLOOD_GLUCOSE, 186.0, null, "mg/dl", ValueSource.DEVICE), mg.single())
        // mol/L: 0.0058 mol/L = 58 * 10^-4 → exponent -4 (0xC)
        val mmol = HealthGattParser.glucose(bytes(0x06, 1, 0, 0xE9, 0x07, 12, 19, 10, 30, 0, 0x3A, 0xC0, 0x11))
        assertEquals(5.8, mmol.single().value, 1e-9)
        assertEquals("mmol/l", mmol.single().unit)
        assertTrue(HealthGattParser.glucose(bytes(0x00, 1, 0, 0xE9, 0x07, 12, 19, 10, 30, 0)).isEmpty())
    }

    @Test fun `pulse oximeter and scale`() {
        val plx = HealthGattParser.parse(0x2A5E, bytes(0x00, *sf(96), *sf(81)))
        assertEquals(listOf(VitalType.OXYGEN_SATURATION, VitalType.PULSE), plx.map { it.type })
        assertEquals(96.0, plx[0].value, 0.0)
        val w = HealthGattParser.parse(0x2A9D, bytes(0x00, 0x4C, 0x40)) // 16460 * 0.005 = 82.3 kg
        assertEquals(82.3, w.single().value, 1e-9)
        assertTrue(HealthGattParser.parse(0x2A9D, bytes(0x00, 0xFF, 0xFF)).isEmpty())
    }

    @Test fun `truncated data is reported, unknown characteristics ignored`() {
        try { HealthGattParser.parse(0x2A35, bytes(0x00, 0x78)); fail() } catch (e: HealthGattParser.MalformedMeasurement) { }
        assertTrue(HealthGattParser.parse(0x2A37, bytes(0x00, 70)).isEmpty())
    }

    @Test fun `uuid helpers`() {
        assertEquals("00001810-0000-1000-8000-00805f9b34fb", HealthDeviceKind.uuidString(0x1810))
        assertEquals(0x2A35, HealthDeviceKind.uuid16Of("00002A35-0000-1000-8000-00805F9B34FB"))
        assertNull(HealthDeviceKind.uuid16Of("6e400001-b5a3-f393-e0a9-e50e24dcca9e"))
        assertEquals(HealthDeviceKind.GLUCOSE, HealthDeviceKind.fromService(0x1808))
    }
}

class VitalsMergerTest {
    private val spokenBp = VitalSign(VitalType.BLOOD_PRESSURE, 140.0, 90.0)
    private val spokenTemp = VitalSign(VitalType.TEMPERATURE, 37.2)
    private val deviceBp = VitalSign(VitalType.BLOOD_PRESSURE, 142.0, 88.0, source = ValueSource.DEVICE)

    @Test fun `device replaces spoken of the same kind and keeps the rest`() {
        val merged = VitalsMerger.merge(listOf(spokenBp, spokenTemp), listOf(deviceBp))
        assertEquals(listOf(spokenTemp, deviceBp), merged)
    }

    @Test fun `latest device reading wins, manual values are never overwritten`() {
        val later = deviceBp.copy(value = 150.0)
        assertEquals(listOf(later), VitalsMerger.merge(emptyList(), listOf(deviceBp, later)))
        val manual = spokenBp.copy(source = ValueSource.MANUAL)
        assertEquals(listOf(manual), VitalsMerger.merge(listOf(manual), listOf(deviceBp)))
    }
}
