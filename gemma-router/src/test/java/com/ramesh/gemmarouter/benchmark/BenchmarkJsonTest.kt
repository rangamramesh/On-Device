package com.ramesh.gemmarouter.benchmark

import com.ramesh.gemmarouter.ComputeBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkJsonTest {

    private val result = BenchmarkResult(
        modelId = "gemma \"3\" 1b",
        backend = ComputeBackend.GPU,
        initMs = 2500.0,
        timeToFirstTokenMs = 312.456,
        prefill = TokenPhase(120, 300.0),
        decode = TokenPhase(64, 4000.0),
        peakMemoryMb = 1500,
        worstThermal = ThermalLevel.LIGHT,
        device = DeviceInfo("Google", "Pixel 9", null, 35, 12000, "arm64-v8a"),
        timestampMs = 1765584000000,
        promptId = "short",
        repeats = 3,
    )

    @Test
    fun `encodes the full result`() {
        val json = BenchmarkJson.encode(listOf(result))
        assertEquals(
            "{\"schemaVersion\":1,\"results\":[{\"modelId\":\"gemma \\\"3\\\" 1b\",\"backend\":\"GPU\"," +
                "\"promptId\":\"short\",\"repeats\":3,\"initMs\":2500,\"timeToFirstTokenMs\":312.46," +
                "\"prefillTokens\":120,\"prefillMs\":300,\"prefillTokensPerSecond\":400," +
                "\"decodeTokens\":64,\"decodeMs\":4000,\"decodeTokensPerSecond\":16," +
                "\"peakMemoryMb\":1500,\"worstThermal\":\"LIGHT\",\"representative\":true," +
                "\"timestampMs\":1765584000000,\"device\":{\"manufacturer\":\"Google\",\"model\":\"Pixel 9\"," +
                "\"socModel\":null,\"androidSdk\":35,\"totalRamMb\":12000,\"abi\":\"arm64-v8a\"}}]}",
            json,
        )
    }

    @Test
    fun `empty list is valid json`() {
        assertEquals("{\"schemaVersion\":1,\"results\":[]}", BenchmarkJson.encode(emptyList()))
    }

    @Test
    fun `missing memory is null and control characters are escaped`() {
        val json = BenchmarkJson.encode(listOf(result.copy(peakMemoryMb = null, modelId = "a\nb")))
        assertTrue(json.contains("\"peakMemoryMb\":null"))
        assertTrue(json.contains("\"modelId\":\"a\\nb\""))
    }

    @Test
    fun `numbers are compact and never NaN`() {
        assertEquals("3", BenchmarkJson.formatNumber(3.0))
        assertEquals("3.5", BenchmarkJson.formatNumber(3.5))
        assertEquals("0.33", BenchmarkJson.formatNumber(1.0 / 3))
        assertEquals("null", BenchmarkJson.formatNumber(Double.NaN))
    }
}
