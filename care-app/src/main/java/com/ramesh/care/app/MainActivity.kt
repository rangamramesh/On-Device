package com.ramesh.care.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ramesh.care.android.ble.BlePermissions
import com.ramesh.care.app.i18n.LocalStrings
import com.ramesh.care.app.i18n.stringsFor
import com.ramesh.care.app.ui.DevicesModel
import com.ramesh.care.app.ui.DevicesScreen
import com.ramesh.care.app.ui.RecordingScreen
import com.ramesh.care.app.ui.ReviewActions
import com.ramesh.care.app.ui.ReviewScreen
import com.ramesh.care.app.ui.SettingsModel
import com.ramesh.care.app.ui.SettingsScreen
import com.ramesh.care.app.ui.TodayScreen
import com.ramesh.care.app.ui.theme.CareTheme

class MainActivity : ComponentActivity() {
    private val vm: CareViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val language by vm.language.collectAsStateWithLifecycle()
            CareTheme {
                CompositionLocalProvider(LocalStrings provides stringsFor(language)) { CareApp(vm) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshModels() // a model may have been downloaded or copied meanwhile
    }
}

@Composable
fun CareApp(vm: CareViewModel) {
    val context = LocalContext.current
    val screen by vm.screen.collectAsStateWithLifecycle()
    val visits by vm.visits.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var bleCheck by remember { mutableIntStateOf(0) } // bumps after permission/enable results to re-read state

    val strings = LocalStrings.current
    val currentStrings by rememberUpdatedState(strings)
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it(currentStrings)) } }

    var pendingVisit by remember { mutableStateOf<String?>(null) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val id = pendingVisit
        pendingVisit = null
        if (granted && id != null) vm.startDictation(id)
    }
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { bleCheck++ }
    val blePermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        bleCheck++
        if (BlePermissions.granted(context) && BlePermissions.adapter(context)?.isEnabled == false) {
            runCatching { enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
        }
    }

    fun dictate(visitId: String) {
        if (vm.recorder.hasPermission()) vm.startDictation(visitId)
        else { pendingVisit = visitId; micPermission.launch(Manifest.permission.RECORD_AUDIO) }
    }

    BackHandler(enabled = screen != Screen.Today) { vm.back() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            when (val s = screen) {
                Screen.Today -> TodayScreen(visits, onDictate = { dictate(it.id) }, onSettings = { vm.open(Screen.Settings) }, onLanguage = vm::setLanguage)

                is Screen.Recording -> {
                    val visit = vm.visit(s.visitId) ?: return@Box
                    val elapsed by vm.recorder.elapsedSeconds.collectAsStateWithLifecycle()
                    val devices by vm.ble.devices.collectAsStateWithLifecycle()
                    RecordingScreen(
                        visit, vm.recorder.level, elapsed, devices,
                        onDiscard = vm::cancelDictation, onFinish = vm::finishDictation, onDevices = { vm.open(Screen.Devices) },
                    )
                }

                is Screen.Review -> {
                    val visit = vm.visit(s.visitId) ?: return@Box
                    val review by vm.review.collectAsStateWithLifecycle()
                    val dictation by vm.dictation.collectAsStateWithLifecycle()
                    val state = review ?: return@Box
                    ReviewScreen(
                        visit, state, dictation,
                        ReviewActions(
                            onBack = vm::back,
                            onSave = vm::saveReport,
                            onAddToDictation = { dictate(s.visitId) },
                            onEditVital = vm::updateVital,
                            onApplySuggestion = vm::applySuggestion,
                            onConfirmVital = vm::confirmVital,
                            onRemoveVital = vm::removeVital,
                            onAddVital = vm::addVital,
                            onToggleFollowUp = vm::toggleFollowUp,
                            onCorrectTranscript = vm::correctTranscript,
                        ),
                    )
                }

                Screen.Settings -> {
                    val choice by vm.speechChoice.collectAsStateWithLifecycle()
                    val installed by vm.installedSpeech.collectAsStateWithLifecycle()
                    val reportModel by vm.reportModel.collectAsStateWithLifecycle()
                    val llm by vm.llmState.collectAsStateWithLifecycle()
                    SettingsScreen(
                        SettingsModel(
                            speechModels = vm.speechModels,
                            recommendedId = choice.model?.id,
                            installed = installed,
                            download = vm::speechDownload,
                            reportModel = reportModel,
                            reportState = llm,
                            totalRamGb = vm.totalRamGb,
                            onDownload = { vm.downloadSpeech(it) },
                            onDelete = vm::deleteSpeech,
                            onRefresh = vm::refreshModels,
                            onDevices = { vm.open(Screen.Devices) },
                            onLanguage = vm::setLanguage,
                        ),
                        onBack = vm::back,
                    )
                }

                Screen.Devices -> {
                    val paired by vm.ble.devices.collectAsStateWithLifecycle()
                    val scanned by vm.scanned.collectAsStateWithLifecycle()
                    val scanning by vm.scanning.collectAsStateWithLifecycle()
                    val ready = remember(bleCheck) { BlePermissions.granted(context) && BlePermissions.available(context) }
                    DevicesScreen(
                        DevicesModel(
                            bluetoothReady = ready,
                            paired = paired,
                            scanned = scanned,
                            scanning = scanning,
                            onScan = vm::startScan,
                            onStopScan = vm::stopScan,
                            onPair = { vm.pair(it); bleCheck++ },
                            onForget = vm::forget,
                            onRequestBluetooth = {
                                if (!BlePermissions.granted(context)) blePermissions.launch(BlePermissions.required)
                                else runCatching { enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                            },
                        ),
                        onBack = vm::back,
                    )
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))
        }
    }
}
