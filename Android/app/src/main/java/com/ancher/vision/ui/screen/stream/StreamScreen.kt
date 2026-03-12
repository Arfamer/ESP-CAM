package com.ancher.vision.ui.screen.stream

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ancher.vision.domain.model.VideoSourceType
import com.ancher.vision.ui.component.CameraPreview

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamScreen(
    onBack: () -> Unit,
    viewModel: StreamViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.onPermissionGranted()
            viewModel.startCamera(lifecycleOwner)
        }
    }
    val filePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.toString()?.let { viewModel.setVideoFilePath(it, lifecycleOwner) }
    }

    LaunchedEffect(Unit) {
        permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Emotion Vision") },
                actions = {
                    FloatingActionButton(
                        onClick = viewModel::toggleSettingsPanel,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = uiState.emoji,
                    style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = uiState.emojiLabel,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            if (uiState.isStreaming) viewModel.stopStream()
                            else viewModel.startStream(lifecycleOwner)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text(if (uiState.isStreaming) "Stop Stream" else "Start Stream")
                    }
                    OutlinedButton(onClick = viewModel::togglePreview) {
                        Text(if (uiState.isPreviewEnabled) "Hide Preview" else "Show Preview")
                    }
                }

                uiState.error?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Commands from PC",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Latest: ${uiState.latestServerCommand}",
                            style = MaterialTheme.typography.bodyMedium
                        )

                        if (uiState.recentServerCommands.isEmpty()) {
                            Text(
                                text = "No commands yet",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            uiState.recentServerCommands.forEachIndexed { index, command ->
                                Text(
                                    text = "${index + 1}. $command",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (uiState.isPreviewEnabled) {
                OutlinedCard(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(14.dp)
                        .size(width = 120.dp, height = 160.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    CameraPreview(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(12.dp)),
                        onSurfaceProvider = { sp ->
                            if (uiState.hasCameraPermission) {
                                if (uiState.isCameraRunning) {
                                    viewModel.attachPreview(sp)
                                } else {
                                    viewModel.startCamera(lifecycleOwner, sp)
                                }
                            } else {
                                viewModel.attachPreview(sp)
                            }
                        }
                    )
                }
            }

            AnimatedVisibility(
                visible = uiState.isSettingsPanelVisible,
                enter = slideInHorizontally(
                    animationSpec = tween(280),
                    initialOffsetX = { it }
                ) + fadeIn(animationSpec = tween(280)),
                exit = slideOutHorizontally(
                    animationSpec = tween(220),
                    targetOffsetX = { it }
                ) + fadeOut(animationSpec = tween(220)),
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                SettingsPanel(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(300.dp),
                    selectedResolution = uiState.selectedResolution,
                    selectedFps = uiState.selectedFps,
                    serverAddress = uiState.serverAddress,
                    signalingPort = uiState.signalingPort,
                    espEnabled = uiState.espEnabled,
                    espAddress = uiState.espAddress,
                    espPort = uiState.espPort,
                    preferHardwareH264 = uiState.preferHardwareH264,
                    sourceType = uiState.videoSourceType,
                    selectedFilePath = uiState.videoFilePath,
                    onResolutionSelected = { viewModel.setResolution(it, lifecycleOwner) },
                    onFpsSelected = { viewModel.setFps(it, lifecycleOwner) },
                    onServerAddressChanged = viewModel::setServerAddress,
                    onSignalingPortChanged = viewModel::setSignalingPort,
                    onEspEnabledChanged = viewModel::setEspEnabled,
                    onEspAddressChanged = viewModel::setEspAddress,
                    onEspPortChanged = viewModel::setEspPort,
                    onHardwareEncodingChanged = { viewModel.setHardwareEncoding(it, lifecycleOwner) },
                    onSourceSelected = { viewModel.setVideoSourceType(it, lifecycleOwner) },
                    onPickFile = { filePickerLauncher.launch("*/*") }
                )
            }
        }
    }
}

@Composable
private fun SettingsPanel(
    modifier: Modifier,
    selectedResolution: String,
    selectedFps: Int,
    serverAddress: String,
    signalingPort: Int,
    espEnabled: Boolean,
    espAddress: String,
    espPort: Int,
    preferHardwareH264: Boolean,
    sourceType: VideoSourceType,
    selectedFilePath: String,
    onResolutionSelected: (String) -> Unit,
    onFpsSelected: (Int) -> Unit,
    onServerAddressChanged: (String) -> Unit,
    onSignalingPortChanged: (Int) -> Unit,
    onEspEnabledChanged: (Boolean) -> Unit,
    onEspAddressChanged: (String) -> Unit,
    onEspPortChanged: (Int) -> Unit,
    onHardwareEncodingChanged: (Boolean) -> Unit,
    onSourceSelected: (VideoSourceType) -> Unit,
    onPickFile: () -> Unit
) {
    val resolutions = listOf("640x480", "1280x720", "1920x1080")
    val fpsList = listOf(15, 24, 30, 60)

    Card(
        modifier = modifier.padding(vertical = 10.dp, horizontal = 8.dp),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Settings", style = MaterialTheme.typography.titleMedium)

            Text("Connection", style = MaterialTheme.typography.labelMedium)
            OutlinedTextField(
                value = serverAddress,
                onValueChange = onServerAddressChanged,
                label = { Text("Server Address (IP)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = signalingPort.toString(),
                onValueChange = { it.toIntOrNull()?.let(onSignalingPortChanged) },
                label = { Text("Signaling Port") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("ESP8266", style = MaterialTheme.typography.labelMedium)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Blink on Happy")
                Switch(
                    checked = espEnabled,
                    onCheckedChange = onEspEnabledChanged
                )
            }
            OutlinedTextField(
                value = espAddress,
                onValueChange = onEspAddressChanged,
                label = { Text("ESP Address (IP)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = espPort.toString(),
                onValueChange = { it.toIntOrNull()?.let(onEspPortChanged) },
                label = { Text("ESP Port") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "Endpoint: http://<ESP_IP>:<PORT>/blink",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text("Resolution", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                resolutions.forEach { value ->
                    OutlinedButton(onClick = { onResolutionSelected(value) }) {
                        Text(
                            text = value,
                            color = if (value == selectedResolution) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }

            Text("FPS", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fpsList.forEach { value ->
                    OutlinedButton(onClick = { onFpsSelected(value) }) {
                        Text(
                            text = value.toString(),
                            color = if (value == selectedFps) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Hardware H.264")
                Switch(
                    checked = preferHardwareH264,
                    onCheckedChange = onHardwareEncodingChanged
                )
            }

            Text("Video source", style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = sourceType == VideoSourceType.CAMERA,
                    onClick = { onSourceSelected(VideoSourceType.CAMERA) }
                )
                Text("Camera")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = sourceType == VideoSourceType.VIDEO_FILE,
                    onClick = { onSourceSelected(VideoSourceType.VIDEO_FILE) }
                )
                Text("Gallery file")
            }
            if (sourceType == VideoSourceType.VIDEO_FILE) {
                OutlinedButton(onClick = onPickFile) {
                    Text("Select from gallery")
                }
                Text(
                    text = if (selectedFilePath.isBlank()) "No file selected" else selectedFilePath,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
