package com.ramesh.gemmarouter.benchmark

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every committed results/ file must be a readable schema-1 benchmark file (T22). */
class ResultsFolderTest {

    private val resultsDir = listOf(File("../results"), File("results")).firstOrNull { it.isDirectory }

    private val required = listOf(
        "modelId", "backend", "promptId", "timeToFirstTokenMs", "prefillTokensPerSecond",
        "decodeTokensPerSecond", "worstThermal", "representative", "device",
    )

    @Test
    fun `committed results files are valid`() {
        val files = resultsDir?.listFiles { f -> f.extension == "json" }.orEmpty()
        files.forEach { file -> check(file.name, file.readText()) }
    }

    @Test
    fun `the app's own output passes the check`() {
        val device = DeviceInfo("Google", "Pixel 9", "Tensor G4", 35, 12_000, "arm64-v8a")
        val result = BenchmarkResult(
            modelId = "gemma3-1b-it-int4", backend = com.ramesh.gemmarouter.ComputeBackend.GPU, promptId = "short",
            repeats = 3, initMs = 1200.0, timeToFirstTokenMs = 300.0,
            prefill = TokenPhase(40, 100.0), decode = TokenPhase(100, 4000.0),
            peakMemoryMb = 1500, worstThermal = ThermalLevel.NONE, timestampMs = 1L, device = device,
        )
        check("generated", BenchmarkJson.encode(listOf(result)))
    }

    private fun check(name: String, text: String) {
        val root = JsonParser.parseString(text).asJsonObject
        assertEquals("$name: schemaVersion", 1, root["schemaVersion"].asInt)
        val results = root.getAsJsonArray("results")
        assertTrue("$name: no results", results.size() > 0)
        results.forEach { r ->
            val o = r as JsonObject
            required.forEach { key -> assertTrue("$name: missing $key", o.has(key)) }
            assertTrue("$name: device.model", o.getAsJsonObject("device").has("model"))
        }
    }
}
