package com.ramesh.gemmarouter.benchmark

import com.google.gson.JsonParser
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.models.KeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultSharingTest {

    private val device = DeviceInfo("Google", "Pixel 9", "Tensor G4", 35, 11_800, "arm64-v8a")
    private fun result(prompt: String = "short") = BenchmarkResult(
        modelId = "gemma3-1b-it-int4", backend = ComputeBackend.GPU, initMs = 1234.56, timeToFirstTokenMs = 300.0,
        prefill = TokenPhase(40, 100.0), decode = TokenPhase(100, 4000.0), peakMemoryMb = 1500,
        worstThermal = ThermalLevel.NONE, device = device, timestampMs = 1_765_584_000_000, promptId = prompt, repeats = 3,
    )

    @Test
    fun `payload holds exactly the allowlisted keys`() {
        val json = JsonParser.parseString(ResultSharing.payload(listOf(result(), result("long")), "0.1.0")).asJsonObject
        assertEquals(setOf("payloadVersion", "libraryVersion", "month", "device", "results"), json.keySet())
        assertEquals(ResultSharing.ALLOWED_DEVICE_KEYS.toSet(), json.getAsJsonObject("device").keySet())
        json.getAsJsonArray("results").forEach {
            assertEquals(ResultSharing.ALLOWED_RESULT_KEYS.toSet(), it.asJsonObject.keySet())
        }
        assertEquals(2, json.getAsJsonArray("results").size())
    }

    @Test
    fun `identifying detail is coarsened or dropped`() {
        val text = ResultSharing.payload(listOf(result()), "0.1.0")
        val json = JsonParser.parseString(text).asJsonObject
        assertEquals("2025-12", json["month"].asString)       // month only, no timestamp
        assertEquals(12, json.getAsJsonObject("device")["ramGb"].asInt) // 11800 MB -> 12 GB
        assertFalse(text.contains("timestampMs"))
        assertFalse(text.contains("abi"))
        assertFalse(text.contains("1234.56"))                 // numbers rounded to 0.1
    }

    @Test
    fun `sharing is off until the user opts in`() {
        val store = object : KeyValueStore {
            val m = mutableMapOf<String, String>()
            override fun get(key: String) = m[key]
            override fun put(key: String, value: String?) { if (value == null) m.remove(key) else m[key] = value }
        }
        val consent = SharingConsent(store)
        assertFalse(consent.isOptedIn)
        consent.isOptedIn = true
        assertTrue(SharingConsent(store).isOptedIn)
        consent.isOptedIn = false
        assertFalse(consent.isOptedIn)
        assertTrue(store.m.isEmpty())
    }
}
