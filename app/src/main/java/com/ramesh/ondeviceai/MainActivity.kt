package com.ramesh.ondeviceai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ramesh.ondeviceai.benchmark.BenchmarkScreen
import com.ramesh.ondeviceai.ui.AiViewModel
import com.ramesh.ondeviceai.ui.screens.HomeScreen
import com.ramesh.ondeviceai.ui.theme.GemmaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GemmaTheme {
                val viewModel: AiViewModel = viewModel()
                var showBenchmark by rememberSaveable { mutableStateOf(false) }
                if (showBenchmark) {
                    // Chat reloads its model when HomeScreen comes back
                    BenchmarkScreen(onBack = { showBenchmark = false })
                } else {
                    HomeScreen(
                        viewModel = viewModel,
                        onOpenBenchmark = {
                            viewModel.releaseEngine() // one model in memory at a time
                            showBenchmark = true
                        },
                    )
                }
            }
        }
    }
}
