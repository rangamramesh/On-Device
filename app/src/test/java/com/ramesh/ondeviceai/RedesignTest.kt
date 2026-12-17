package com.ramesh.ondeviceai

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.benchmark.BenchmarkResult
import com.ramesh.gemmarouter.benchmark.DeviceInfo
import com.ramesh.gemmarouter.benchmark.ThermalLevel
import com.ramesh.gemmarouter.benchmark.TokenPhase
import com.ramesh.gemmarouter.models.ModelSpec
import com.ramesh.gemmarouter.router.RoutingPolicy
import com.ramesh.ondeviceai.benchmark.downloadStatus
import com.ramesh.ondeviceai.benchmark.headlineResult
import com.ramesh.ondeviceai.benchmark.heatLabel
import com.ramesh.ondeviceai.benchmark.modelDetails
import com.ramesh.ondeviceai.benchmark.worstHeat
import com.ramesh.ondeviceai.ui.UiState
import com.ramesh.ondeviceai.ui.modelDisplayName
import com.ramesh.ondeviceai.ui.screens.canSend
import com.ramesh.ondeviceai.ui.screens.policyHelp
import com.ramesh.ondeviceai.ui.screens.statusLine
import com.ramesh.ondeviceai.ui.theme.DarkColors
import com.ramesh.ondeviceai.ui.theme.LightColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedesignTest {

    @Test
    fun `status line follows the engine and the routing policy`() {
        val ready = UiState(engineState = EngineState.Ready, modelLabel = "Gemma 3 1B", backendLabel = "GPU")
        assertEquals("Gemma 3 1B · GPU", statusLine(ready))
        assertEquals("Gemma 3 1B · GPU · phone only", statusLine(ready.copy(routingPolicy = RoutingPolicy.ON_DEVICE_ONLY)))
        assertEquals("Generating…", statusLine(ready.copy(isGenerating = true)))
        assertEquals("Starting Gemma 3 1B…", statusLine(ready.copy(engineState = EngineState.Loading)))
        assertEquals("No model on this phone", statusLine(UiState(engineState = EngineState.Error("Model not found at: /x"))))
        assertEquals("Model failed to load", statusLine(UiState(engineState = EngineState.Error("Engine init failed: boom"))))
        assertEquals("Cloud fallback · Gemini", statusLine(UiState(engineState = EngineState.Error("Model not found"), cloudAvailable = true)))
    }

    @Test
    fun `sending needs a ready engine or a usable cloud, and no answer in progress`() {
        assertTrue(canSend(UiState(engineState = EngineState.Ready)))
        assertFalse(canSend(UiState(engineState = EngineState.Ready, isGenerating = true)))
        assertTrue(canSend(UiState(engineState = EngineState.Loading))) // waits for the model
        assertTrue(canSend(UiState(engineState = EngineState.Loading, cloudAvailable = true)))
        assertTrue(canSend(UiState(engineState = EngineState.Loading, cloudAvailable = true, routingPolicy = RoutingPolicy.ON_DEVICE_ONLY)))
    }

    @Test
    fun `policy help text explains each choice`() {
        assertEquals("Private: nothing leaves the phone.", policyHelp(RoutingPolicy.ON_DEVICE_ONLY, true))
        assertEquals("Cloud isn’t set up, so answers stay on the phone.", policyHelp(RoutingPolicy.PREFER_CLOUD, false))
        assertEquals("Cloud first, phone if the cloud fails.", policyHelp(RoutingPolicy.PREFER_CLOUD, true))
    }

    @Test
    fun `model names and details read well`() {
        assertEquals("Copied model", modelDisplayName("model.litertlm"))
        assertEquals("Gemma 3 1B", modelDisplayName("Gemma 3 1B"))
        val spec = ModelSpec("g", "Gemma 4 E2B", "o/r", "a".repeat(40), "f.litertlm", 2_588_147_712, null, 8, true, "Gemma Terms of Use", "https://ai.google.dev/gemma/terms", true)
        assertEquals("2.6 GB · needs 8 GB RAM", modelDetails(spec))
        assertEquals("584 MB · needs 6 GB RAM", modelDetails(spec.copy(sizeBytes = 584_417_280, minRamGb = 6, supportsImages = false)))
        assertEquals(listOf("Text", "Image"), com.ramesh.ondeviceai.benchmark.modelCapabilities(spec))
        assertEquals(listOf("Text"), com.ramesh.ondeviceai.benchmark.modelCapabilities(spec.copy(supportsImages = false)))
        assertEquals("584 MB", com.ramesh.ondeviceai.benchmark.bytesText(584_417_280))
        assertEquals("3.7 GB", com.ramesh.ondeviceai.benchmark.bytesText(3_655_827_456))
        val rows = com.ramesh.ondeviceai.benchmark.modelInfoRows(spec.copy(supportsImages = false), "Runs on this phone", "Downloaded").toMap()
        assertEquals("Text only. Questions with images are answered in the cloud.", rows["Works with"])
        assertEquals("Phones with 8 GB RAM or more", rows["Memory needed"])
        assertEquals("41% · 240 of 584 MB", downloadStatus(240_000_000, 584_417_280))
    }

    @Test
    fun `benchmark headline uses the medium prompt and the hottest known state`() {
        val device = DeviceInfo("Google", "Pixel 8", "Tensor G3", 35, 8_000, "arm64-v8a")
        fun r(p: String, heat: ThermalLevel) = BenchmarkResult("m", ComputeBackend.GPU, 1000.0, 300.0, TokenPhase(10, 100.0), TokenPhase(10, 400.0), 1500, heat, device, 1L, p, 3)
        val rs = listOf(r("short", ThermalLevel.NONE), r("medium", ThermalLevel.UNKNOWN), r("long", ThermalLevel.SEVERE))
        assertEquals("medium", headlineResult(rs).promptId)
        assertEquals("short", headlineResult(rs.take(1)).promptId)
        assertEquals(ThermalLevel.SEVERE, worstHeat(rs))
        assertEquals(ThermalLevel.UNKNOWN, worstHeat(listOf(r("x", ThermalLevel.UNKNOWN))))
        assertEquals("Normal", heatLabel(ThermalLevel.NONE))
        assertEquals("Severe", heatLabel(ThermalLevel.SEVERE))
    }

    /** WCAG 2.1 contrast ratio. */
    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun `text colours meet WCAG AA (4,5 to 1) on their containers in both themes`() {
        for ((name, s) in listOf("light" to LightColors, "dark" to DarkColors)) {
            val pairs = mapOf(
                "primary" to (s.onPrimary to s.primary), "primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
                "secondary" to (s.onSecondary to s.secondary), "secondaryContainer" to (s.onSecondaryContainer to s.secondaryContainer),
                "tertiary" to (s.onTertiary to s.tertiary), "tertiaryContainer" to (s.onTertiaryContainer to s.tertiaryContainer),
                "error" to (s.onError to s.error), "errorContainer" to (s.onErrorContainer to s.errorContainer),
                "surface" to (s.onSurface to s.surface), "surfaceVariantText" to (s.onSurfaceVariant to s.surfaceContainerHigh),
                "inverse" to (s.inverseOnSurface to s.inverseSurface),
            )
            for ((role, p) in pairs) {
                val ratio = contrast(p.first, p.second)
                assertTrue("$name $role contrast $ratio < 4.5", ratio >= 4.5)
            }
        }
    }

    @Test
    fun `brand colours come from the Figma tokens`() {
        assertEquals(Color(0xFF5A46D3), LightColors.primary)
        assertEquals(Color(0xFF006A64), LightColors.secondary)
        assertEquals(Color(0xFF835500), LightColors.tertiary)
        assertEquals(Color(0xFFC7BFFF), DarkColors.primary)
        assertEquals(Color(0xFF141318), DarkColors.surface)
    }
}
