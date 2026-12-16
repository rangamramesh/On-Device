package com.ramesh.ondeviceai

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ramesh.ondeviceai.background.BackgroundBenchmarks
import com.ramesh.ondeviceai.benchmark.BenchmarkScreen
import com.ramesh.ondeviceai.benchmark.ModelsScreen
import com.ramesh.ondeviceai.ui.AiViewModel
import com.ramesh.ondeviceai.ui.screens.HomeScreen
import com.ramesh.ondeviceai.ui.screens.WelcomeScreen
import com.ramesh.ondeviceai.ui.theme.GemmaTheme

/** Top-level destinations. */
enum class Destination { Welcome, Chat, Benchmark, Models }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        BackgroundBenchmarks.apply(this) // idle-time benchmarks, on unless turned off in Benchmark
        val prefs = getSharedPreferences("app", Context.MODE_PRIVATE)
        val start = if (prefs.getBoolean(KEY_ONBOARDED, false)) Destination.Chat else Destination.Welcome
        setContent {
            GemmaTheme {
                val viewModel: AiViewModel = viewModel()
                var destination by rememberSaveable { mutableStateOf(start) }
                val finishOnboarding: (Destination) -> Unit = { next -> prefs.edit { putBoolean(KEY_ONBOARDED, true) }; destination = next }
                // Benchmark and Models free the chat model; the chat reloads it when it comes back
                val leaveChat: (Destination) -> Unit = { next -> viewModel.releaseEngine(); destination = next }
                when (destination) {
                    Destination.Welcome -> WelcomeScreen(onGetModel = { finishOnboarding(Destination.Models) }, onSkip = { finishOnboarding(Destination.Chat) })
                    Destination.Chat -> HomeScreen(
                        viewModel = viewModel,
                        onOpenBenchmark = { leaveChat(Destination.Benchmark) },
                        onOpenModels = { leaveChat(Destination.Models) },
                    )
                    Destination.Benchmark -> BenchmarkScreen(onBack = { destination = Destination.Chat })
                    Destination.Models -> ModelsScreen(onBack = { destination = Destination.Chat })
                }
            }
        }
    }

    private companion object {
        const val KEY_ONBOARDED = "onboarded"
    }
}
