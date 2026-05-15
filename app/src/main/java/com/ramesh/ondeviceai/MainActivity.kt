package com.ramesh.ondeviceai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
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
                HomeScreen(viewModel = viewModel)
            }
        }
    }
}
