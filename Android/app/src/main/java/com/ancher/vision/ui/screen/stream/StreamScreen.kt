package com.ancher.vision.ui.screen.stream

import android.Manifest
import android.content.pm.PackageManager
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.ancher.vision.R
import com.ancher.vision.domain.model.VideoSourceType
import com.ancher.vision.settings.model.AnimationEngine
import com.ancher.vision.ui.component.CameraPreview
import app.rive.runtime.kotlin.RiveAnimationView
import app.rive.runtime.kotlin.core.Alignment as RiveAlignment
import app.rive.runtime.kotlin.core.Fit
import app.rive.runtime.kotlin.renderers.PointerEvents
import kotlinx.coroutines.delay

private enum class KoalaOneShotType {
    Wink,
    Surprised
}

private enum class AppTab(val title: String, val icon: ImageVector) {
    Chat("Чат", Icons.Default.ChatBubble),
    Preview("Предпросмотр", Icons.Default.Videocam),
    Settings("Настройки", Icons.Default.Settings),
    Debug("Отладка", Icons.Default.BugReport)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamScreen(
    viewModel: StreamViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(AppTab.Chat.ordinal) }
    val selectedTab = remember(selectedTabIndex) { AppTab.entries[selectedTabIndex] }
    val koalaComposition by rememberLottieComposition(
        LottieCompositionSpec.Asset("Koala - normal.lottie")
    )
    val winkComposition by rememberLottieComposition(
        LottieCompositionSpec.Asset("Koala wink.lottie")
    )
    val surprisedComposition by rememberLottieComposition(
        LottieCompositionSpec.Asset("Koala surprised.lottie")
    )
    var activeOneShot by remember { mutableStateOf<KoalaOneShotType?>(null) }
    val oneShotQueue = remember { mutableStateListOf<KoalaOneShotType>() }
    var playedWinkTick by remember { mutableStateOf(0L) }
    var playedSurprisedTick by remember { mutableStateOf(0L) }
    var shouldFinishCycle by remember { mutableStateOf(false) }
    val shouldAnimateKoala = (uiState.isUserSpeaking || shouldFinishCycle) && activeOneShot == null
    val koalaAnimatedProgress by animateLottieCompositionAsState(
        composition = koalaComposition,
        isPlaying = shouldAnimateKoala,
        restartOnPlay = false,
        iterations = LottieConstants.IterateForever
    )
    val winkProgress by animateLottieCompositionAsState(
        composition = winkComposition,
        isPlaying = activeOneShot == KoalaOneShotType.Wink,
        restartOnPlay = true,
        iterations = 1
    )
    val surprisedProgress by animateLottieCompositionAsState(
        composition = surprisedComposition,
        isPlaying = activeOneShot == KoalaOneShotType.Surprised,
        restartOnPlay = true,
        iterations = 1
    )

    LaunchedEffect(uiState.isUserSpeaking) {
        if (uiState.isUserSpeaking) {
            shouldFinishCycle = false
        } else if (koalaAnimatedProgress > 0.001f) {
            // Speech ended mid-cycle: keep playing until current loop reaches the end.
            shouldFinishCycle = true
        }
    }

    LaunchedEffect(koalaAnimatedProgress, uiState.isUserSpeaking, shouldFinishCycle) {
        if (!uiState.isUserSpeaking && shouldFinishCycle && koalaAnimatedProgress >= 0.995f) {
            shouldFinishCycle = false
        }
    }

    LaunchedEffect(uiState.winkAnimationTick) {
        if (uiState.winkAnimationTick > playedWinkTick) {
            playedWinkTick = uiState.winkAnimationTick
            oneShotQueue.add(KoalaOneShotType.Wink)
        }
    }

    LaunchedEffect(uiState.surprisedAnimationTick) {
        if (uiState.surprisedAnimationTick > playedSurprisedTick) {
            playedSurprisedTick = uiState.surprisedAnimationTick
            oneShotQueue.add(KoalaOneShotType.Surprised)
        }
    }

    LaunchedEffect(activeOneShot, oneShotQueue.size) {
        if (activeOneShot == null && oneShotQueue.isNotEmpty()) {
            // Non-default animation has priority: normal cycle should not "finish queue" afterwards.
            shouldFinishCycle = false
            activeOneShot = oneShotQueue.removeAt(0)
        }
    }

    LaunchedEffect(activeOneShot, winkProgress, surprisedProgress, uiState.animationEngine) {
        val completed = when (uiState.animationEngine) {
            AnimationEngine.RIVE -> {
                if (activeOneShot != null) {
                    delay(900L)
                    true
                } else {
                    false
                }
            }

            AnimationEngine.LOTTIE -> when (activeOneShot) {
                KoalaOneShotType.Wink -> winkProgress >= 0.995f
                KoalaOneShotType.Surprised -> surprisedProgress >= 0.995f
                null -> false
            }
        }

        if (completed) {
            // After any one-shot we return to static normal frame unless user is currently speaking.
            shouldFinishCycle = false
            activeOneShot = null
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.onPermissionGranted()
            viewModel.startCamera(lifecycleOwner)
        }
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startStream(lifecycleOwner)
        }
    }
    val filePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.toString()?.let { viewModel.setVideoFilePath(it, lifecycleOwner) }
    }

    LaunchedEffect(Unit) {
        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    LaunchedEffect(selectedTab) {
        viewModel.setPreviewEnabled(selectedTab == AppTab.Preview)
    }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        topBar = {
            Surface(
                tonalElevation = 1.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (uiState.isStreaming) "Поток активен" else "Поток остановлен",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        icon = { Icon(tab.icon, contentDescription = tab.title) },
                        label = { Text(tab.title) }
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
        ) {
            when (selectedTab) {
                AppTab.Chat -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 20.dp, horizontal = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                when (uiState.animationEngine) {
                                    AnimationEngine.LOTTIE -> {
                                        if (koalaComposition != null) {
                                            when (activeOneShot) {
                                                KoalaOneShotType.Wink -> {
                                                    LottieAnimation(
                                                        composition = winkComposition,
                                                        progress = { winkProgress },
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(220.dp)
                                                    )
                                                }

                                                KoalaOneShotType.Surprised -> {
                                                    LottieAnimation(
                                                        composition = surprisedComposition,
                                                        progress = { surprisedProgress },
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(220.dp)
                                                    )
                                                }

                                                null -> {
                                                    LottieAnimation(
                                                        composition = koalaComposition,
                                                        progress = { if (shouldAnimateKoala) koalaAnimatedProgress else 0f },
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(220.dp)
                                                    )
                                                }
                                            }
                                        } else {
                                            Text(
                                                text = "Koala",
                                                style = MaterialTheme.typography.headlineMedium
                                            )
                                        }
                                    }

                                    AnimationEngine.RIVE -> {
                                        RiveBotAnimation(
                                            streamConnected = uiState.isStreaming,
                                            faceXNormalized = uiState.faceXNormalized,
                                            faceYNormalized = uiState.faceYNormalized,
                                            faceWidthNormalized = uiState.faceWidthNormalized,
                                            useFrontCamera = uiState.useFrontCamera,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(220.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = if (uiState.isUserSpeaking) "Слушаю..." else "Готов к диалогу",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Ответ нейросети", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Статус: ${uiState.llmStatus}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(160.dp)
                                        .background(
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        text = if (uiState.llmText.isBlank()) "Здесь появится последний ответ..." else uiState.llmText,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                if (uiState.isStreaming) {
                                    viewModel.stopStream()
                                } else {
                                    val hasMicPermission = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasMicPermission) {
                                        viewModel.startStream(lifecycleOwner)
                                    } else {
                                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Text(if (uiState.isStreaming) "Остановить поток" else "Запустить поток")
                        }

                        Text(
                            text = "Активных подключений: ${uiState.connectionCount}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                AppTab.Preview -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Предпросмотр камеры",
                            style = MaterialTheme.typography.titleMedium
                        )
                        OutlinedButton(
                            onClick = { viewModel.toggleCameraLens(lifecycleOwner) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cameraswitch,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (uiState.useFrontCamera) {
                                    "Сейчас: фронтальная (нажмите для задней)"
                                } else {
                                    "Сейчас: задняя (нажмите для фронтальной)"
                                }
                            )
                        }
                        OutlinedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            if (!uiState.hasCameraPermission) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Нет доступа к камере",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            } else {
                                CameraPreview(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(20.dp)),
                                    onSurfaceProvider = { sp ->
                                        if (uiState.isCameraRunning) {
                                            viewModel.attachPreview(sp)
                                        } else {
                                            viewModel.startCamera(lifecycleOwner, sp)
                                        }
                                    }
                                )
                            }
                        }
                        Text(
                            text = "Предпросмотр включается при переходе на эту вкладку.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                AppTab.Settings -> {
                    SettingsPanel(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        selectedResolution = uiState.selectedResolution,
                        selectedFps = uiState.selectedFps,
                        serverAddress = uiState.serverAddress,
                        signalingPort = uiState.signalingPort,
                        espEnabled = uiState.espEnabled,
                        espTrackingEnabled = uiState.espTrackingEnabled,
                        espVoiceEnabled = uiState.espVoiceEnabled,
                        espHappyEnabled = uiState.espHappyEnabled,
                        espAddress = uiState.espAddress,
                        espPort = uiState.espPort,
                        isEspDiscoveryRunning = uiState.isEspDiscoveryRunning,
                        espDiscoveryStatus = uiState.espDiscoveryStatus,
                        preferHardwareH264 = uiState.preferHardwareH264,
                        animationEngine = uiState.animationEngine,
                        sourceType = uiState.videoSourceType,
                        selectedFilePath = uiState.videoFilePath,
                        onResolutionSelected = { viewModel.setResolution(it, lifecycleOwner) },
                        onFpsSelected = { viewModel.setFps(it, lifecycleOwner) },
                        onServerAddressChanged = viewModel::setServerAddress,
                        onSignalingPortChanged = viewModel::setSignalingPort,
                        onEspEnabledChanged = viewModel::setEspEnabled,
                        onEspTrackingEnabledChanged = viewModel::setEspTrackingEnabled,
                        onEspVoiceEnabledChanged = viewModel::setEspVoiceEnabled,
                        onEspHappyEnabledChanged = viewModel::setEspHappyEnabled,
                        onEspAddressChanged = viewModel::setEspAddress,
                        onEspPortChanged = viewModel::setEspPort,
                        onFindEspClicked = viewModel::discoverEspAddress,
                        onHardwareEncodingChanged = { viewModel.setHardwareEncoding(it, lifecycleOwner) },
                        onAnimationEngineSelected = viewModel::setAnimationEngine,
                        onSourceSelected = { viewModel.setVideoSourceType(it, lifecycleOwner) },
                        onPickFile = { filePickerLauncher.launch("*/*") }
                    )
                }

                AppTab.Debug -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Распознавание речи (Vosk)", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Статус: ${uiState.asrStatus}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(140.dp)
                                        .background(
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = if (uiState.asrText.isBlank()) "..." else uiState.asrText,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Команды от сервера", style = MaterialTheme.typography.titleSmall)
                                Text("Последняя: ${uiState.latestServerCommand}")
                                if (uiState.recentServerCommands.isEmpty()) {
                                    Text(
                                        text = "Команд пока нет",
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
                        uiState.error?.let { error ->
                            Text(
                                text = "Ошибка: $error",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val RIVE_INTERACTIVE_ARTBOARD = "O11Y-Interactive"
private const val RIVE_EXPRESSION_ARTBOARD = "O11Y-Expression"
private const val RIVE_INTERACTIVE_SM_IDLE02 = "O11Y-Interact-Idle02"
private const val RIVE_INTERACTIVE_SM_IDLE01 = "O11Y-Interact-Idle01"
private const val RIVE_INTERACTIVE_SM_ICONS = "O11Y-Interact-Icons"
private const val RIVE_EXPRESSION_SM_UPSET = "O11Y-Upset"
private const val RIVE_INPUT_EYES_FOLLOW = "Eyes Follow"
private const val RIVE_INPUT_EYES_CENTER = "Eyes Center"
private const val RIVE_INPUT_HIT = "Hit"
private const val RIVE_INPUT_AXIS_X = "xAxis"
private const val RIVE_INPUT_AXIS_Y = "yAxis"
private const val RIVE_DEFAULT_FACE_Y = 0.45f
private const val RIVE_LOOK_STRENGTH_X = 0.82f
private const val RIVE_LOOK_STRENGTH_Y = 0.55f
private const val RIVE_TRACK_SMOOTH_ALPHA = 0.18f
private const val RIVE_RETURN_SMOOTH_ALPHA = 0.22f
private const val RIVE_POINTER_X_MIN = 0.32f
private const val RIVE_POINTER_X_MAX = 0.68f
private const val RIVE_POINTER_Y_MIN = 0.34f
private const val RIVE_POINTER_Y_MAX = 0.60f
private const val RIVE_POINTER_MOVE_EPS_PX = 0.75f
private const val RIVE_NUMBER_LOOK_EPS = 0.08f
private const val RIVE_FACE_GAP_HOLD_MS = 1500L
private const val RIVE_CENTER_ENTER_ZONE_WIDTH = 0.10f
private const val RIVE_CENTER_ENTER_ZONE_HEIGHT = 0.10f
private const val RIVE_CENTER_EXIT_ZONE_WIDTH = 0.14f
private const val RIVE_CENTER_EXIT_ZONE_HEIGHT = 0.14f
private const val RIVE_PROXIMITY_HIT_THRESHOLD = 0.60f
private const val RIVE_PROXIMITY_RELEASE_THRESHOLD = 0.52f
private const val RIVE_HIT_TO_UPSET_DELAY_MS = 180L
private const val RIVE_UPSET_STATE_MS = 1500L

private data class RiveInteractiveRuntime(
    var initialized: Boolean = false,
    var followEnabled: Boolean? = null,
    var centerEnabled: Boolean? = null,
    var noCenterEnabled: Boolean? = null,
    var hasFollowInput: Boolean = true,
    var hasCenterInput: Boolean = true,
    var hasNoCenterInput: Boolean = false,
    var activeTrackingStateMachine: String? = null,
    var pointerDown: Boolean = false,
    var lastPointerX: Float = -1f,
    var lastPointerY: Float = -1f,
    var lastLookX: Float? = null,
    var lastLookY: Float? = null,
    var upsetSwitchAtMs: Long = 0L,
    var upsetUntilMs: Long = 0L,
    var proximityTriggered: Boolean = false,
    var inUpsetMode: Boolean = false,
    var activeArtboardName: String = RIVE_INTERACTIVE_ARTBOARD,
    var lastFaceAtMs: Long = 0L,
    var lastFaceXNorm: Float? = null,
    var lastFaceYNorm: Float? = null,
    var smoothedFaceX: Float? = null,
    var smoothedFaceY: Float? = null,
    var centerLatched: Boolean = true,
    var trackingInputsResolved: Boolean = false,
    var followInputName: String = RIVE_INPUT_EYES_FOLLOW,
    var centerInputName: String = RIVE_INPUT_EYES_CENTER,
    var noCenterInputName: String? = null,
    var lookXInputName: String? = RIVE_INPUT_AXIS_X,
    var lookYInputName: String? = RIVE_INPUT_AXIS_Y,
    var supportsNumberLook: Boolean = false
)

@Composable
private fun RiveBotAnimation(
    streamConnected: Boolean,
    faceXNormalized: Float?,
    faceYNormalized: Float?,
    faceWidthNormalized: Float?,
    useFrontCamera: Boolean,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            runCatching {
                RiveAnimationView(context).apply {
                    fit = Fit.CONTAIN
                    alignment = RiveAlignment.CENTER
                    multiTouchEnabled = false
                    isClickable = true
                    setOnClickListener { fireTapGlitch() }
                    // Consume real touch events so finger drag no longer controls eye tracking.
                    setOnTouchListener { v, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_UP -> {
                                v.performClick()
                                true
                            }

                            MotionEvent.ACTION_DOWN,
                            MotionEvent.ACTION_MOVE,
                            MotionEvent.ACTION_CANCEL -> true
                            else -> true
                        }
                    }
                    setRiveResource(
                        R.raw.o11y,
                        artboardName = RIVE_INTERACTIVE_ARTBOARD,
                        autoplay = false
                    )
                }
            }.getOrElse {
                // Safe fallback if native Rive lib is unavailable on a given device/build.
                FrameLayout(context).apply {
                    addView(
                        TextView(context).apply {
                            text = "Rive unavailable"
                            gravity = Gravity.CENTER
                            setTextColor(ContextCompat.getColor(context, android.R.color.holo_red_light))
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                        }
                    )
                }
            }
        },
        update = { view ->
            val riveView = view as? RiveAnimationView ?: return@AndroidView
            val runtime = (riveView.tag as? RiveInteractiveRuntime) ?: RiveInteractiveRuntime().also {
                riveView.tag = it
            }

            if (!streamConnected) {
                riveView.releaseVirtualPointer(runtime)
                if (runtime.initialized) {
                    runCatching { riveView.stop() }
                }
                runtime.initialized = false
                runtime.followEnabled = null
                runtime.centerEnabled = null
                runtime.noCenterEnabled = null
                runtime.hasFollowInput = true
                runtime.hasCenterInput = true
                runtime.hasNoCenterInput = false
                runtime.activeTrackingStateMachine = null
                runtime.smoothedFaceX = null
                runtime.smoothedFaceY = null
                runtime.centerLatched = true
                runtime.trackingInputsResolved = false
                runtime.followInputName = RIVE_INPUT_EYES_FOLLOW
                runtime.centerInputName = RIVE_INPUT_EYES_CENTER
                runtime.noCenterInputName = null
                runtime.lookXInputName = RIVE_INPUT_AXIS_X
                runtime.lookYInputName = RIVE_INPUT_AXIS_Y
                runtime.supportsNumberLook = false
                runtime.lastLookX = null
                runtime.lastLookY = null
                runtime.upsetSwitchAtMs = 0L
                runtime.upsetUntilMs = 0L
                runtime.proximityTriggered = false
                runtime.inUpsetMode = false
                runtime.activeArtboardName = RIVE_INTERACTIVE_ARTBOARD
                runtime.lastFaceAtMs = 0L
                runtime.lastFaceXNorm = null
                runtime.lastFaceYNorm = null
                return@AndroidView
            }

            if (!runtime.initialized) {
                runtime.initialized = true
            }

            val nowMs = System.currentTimeMillis()
            val faceWidth = faceWidthNormalized?.coerceIn(0f, 1f) ?: 0f

            if (runtime.inUpsetMode) {
                if (nowMs < runtime.upsetSwitchAtMs) {
                    // Short bridge: keep Idle02 + Hit visible before switching to upset scene.
                    riveView.ensureArtboard(runtime, RIVE_INTERACTIVE_ARTBOARD)
                    riveView.ensureTrackingStateMachine(runtime, RIVE_INTERACTIVE_SM_IDLE02)
                    riveView.updateTrackingMode(
                        runtime = runtime,
                        follow = false,
                        center = true,
                        noCenter = false
                    )
                    riveView.releaseVirtualPointer(runtime)
                    return@AndroidView
                }
                if (nowMs < runtime.upsetUntilMs) {
                    riveView.ensureArtboard(runtime, RIVE_EXPRESSION_ARTBOARD)
                    riveView.ensureTrackingStateMachine(runtime, RIVE_EXPRESSION_SM_UPSET)
                    return@AndroidView
                }
                runtime.inUpsetMode = false
                riveView.ensureArtboard(runtime, RIVE_INTERACTIVE_ARTBOARD)
            }

            if (!runtime.proximityTriggered && faceWidth >= RIVE_PROXIMITY_HIT_THRESHOLD) {
                runtime.proximityTriggered = true
                riveView.startUpsetTransition(runtime, nowMs)
                return@AndroidView
            }
            if (runtime.proximityTriggered && faceWidth <= RIVE_PROXIMITY_RELEASE_THRESHOLD) {
                runtime.proximityTriggered = false
            }

            riveView.ensureArtboard(runtime, RIVE_INTERACTIVE_ARTBOARD)
            riveView.resolveTrackingInputs(runtime)

            val targetStateMachine = RIVE_INTERACTIVE_SM_IDLE02
            riveView.ensureTrackingStateMachine(runtime, targetStateMachine)

            val trackedXRawNow = faceXNormalized
                ?.coerceIn(0f, 1f)
                ?.let { if (useFrontCamera) 1f - it else it }
                ?.coerceIn(0f, 1f)
            val trackedYRawNow = (faceYNormalized ?: RIVE_DEFAULT_FACE_Y).coerceIn(0f, 1f)

            if (trackedXRawNow != null) {
                runtime.lastFaceAtMs = nowMs
                runtime.lastFaceXNorm = trackedXRawNow
                runtime.lastFaceYNorm = trackedYRawNow
            }
            val hasHeldFace =
                runtime.lastFaceXNorm != null && (nowMs - runtime.lastFaceAtMs) <= RIVE_FACE_GAP_HOLD_MS
            val trackedXRaw = trackedXRawNow ?: runtime.lastFaceXNorm?.takeIf { hasHeldFace }
            val trackedYRaw = when {
                trackedXRawNow != null -> trackedYRawNow
                hasHeldFace -> runtime.lastFaceYNorm ?: RIVE_DEFAULT_FACE_Y
                else -> RIVE_DEFAULT_FACE_Y
            }

            val hasFace = trackedXRaw != null
            val targetXNorm = trackedXRaw ?: 0.5f
            val targetYNorm = if (hasFace) trackedYRaw else 0.5f
            val smoothingAlpha = if (hasFace) RIVE_TRACK_SMOOTH_ALPHA else RIVE_RETURN_SMOOTH_ALPHA
            runtime.smoothedFaceX = smoothAxis(runtime.smoothedFaceX, targetXNorm, smoothingAlpha)
            runtime.smoothedFaceY = smoothAxis(runtime.smoothedFaceY, targetYNorm, smoothingAlpha)

            val stabilizedX = runtime.smoothedFaceX ?: targetXNorm
            val stabilizedY = runtime.smoothedFaceY ?: targetYNorm

            val trackedX = (0.5f + (stabilizedX - 0.5f) * RIVE_LOOK_STRENGTH_X)
                .coerceIn(RIVE_POINTER_X_MIN, RIVE_POINTER_X_MAX)
            val trackedY = (0.5f + (stabilizedY - 0.5f) * RIVE_LOOK_STRENGTH_Y)
                .coerceIn(RIVE_POINTER_Y_MIN, RIVE_POINTER_Y_MAX)
            val centerDx = kotlin.math.abs(stabilizedX - 0.5f)
            val centerDy = kotlin.math.abs(stabilizedY - 0.5f)
            val inCenterEnterZone = hasFace &&
                centerDx <= (RIVE_CENTER_ENTER_ZONE_WIDTH * 0.5f) &&
                centerDy <= (RIVE_CENTER_ENTER_ZONE_HEIGHT * 0.5f)
            val inCenterExitZone = hasFace &&
                centerDx <= (RIVE_CENTER_EXIT_ZONE_WIDTH * 0.5f) &&
                centerDy <= (RIVE_CENTER_EXIT_ZONE_HEIGHT * 0.5f)
            runtime.centerLatched = when {
                !hasFace -> true
                inCenterEnterZone -> true
                runtime.centerLatched && inCenterExitZone -> true
                else -> false
            }
            val shouldTrackFace = hasFace && !runtime.centerLatched
            val followMode = shouldTrackFace
            val centerMode = !shouldTrackFace
            riveView.updateTrackingMode(
                runtime = runtime,
                follow = followMode,
                center = centerMode,
                noCenter = followMode
            )

            if (shouldTrackFace) {
                riveView.pushVirtualPointer(runtime, trackedX = trackedX, trackedY = trackedY)
            } else {
                riveView.releaseVirtualPointer(runtime)
            }
        }
    )
}

private fun smoothAxis(previous: Float?, next: Float, alpha: Float): Float {
    val p = previous ?: next
    return p + (next - p) * alpha
}

private fun normalizedToAxisPercent(value: Float): Float {
    return (value.coerceIn(0f, 1f) * 100f)
}

private fun String.normalizedForSearch(): String {
    return lowercase()
        .replace(" ", "")
        .replace("-", "")
        .replace("_", "")
}

private fun RiveAnimationView.resolveTrackingInputs(runtime: RiveInteractiveRuntime) {
    if (runtime.trackingInputsResolved) return
    val axisStateMachine = runCatching { controller.activeArtboard?.stateMachine(RIVE_INTERACTIVE_SM_IDLE01) }
        .getOrNull()

    val axisInputNames = axisStateMachine?.inputs
        ?.filter { !it.isBoolean && !it.isTrigger }
        ?.map { it.name }
        .orEmpty()
    val axisXName = axisInputNames.firstOrNull {
        it.normalizedForSearch() == RIVE_INPUT_AXIS_X.normalizedForSearch()
    }
    val axisYName = axisInputNames.firstOrNull {
        it.normalizedForSearch() == RIVE_INPUT_AXIS_Y.normalizedForSearch()
    }
    runtime.lookXInputName = axisXName ?: RIVE_INPUT_AXIS_X
    runtime.lookYInputName = axisYName ?: RIVE_INPUT_AXIS_Y
    runtime.supportsNumberLook = axisXName != null && axisYName != null

    val fallbackStateMachine = runCatching { controller.activeArtboard?.stateMachine(RIVE_INTERACTIVE_SM_IDLE02) }
        .getOrNull()
    val boolInputs = fallbackStateMachine?.inputs
        ?.filter { it.isBoolean }
        ?.map { it.name }
        .orEmpty()

    val followName = boolInputs.firstOrNull { it.normalizedForSearch().contains("follow") }
    val centerName = boolInputs.firstOrNull {
        val normalized = it.normalizedForSearch()
        normalized.contains("center") &&
            !normalized.contains("nocenter") &&
            !(normalized.contains("no") && normalized.contains("center"))
    }
    runtime.noCenterInputName = boolInputs.firstOrNull {
        val normalized = it.normalizedForSearch()
        normalized.contains("nocenter") || (normalized.contains("no") && normalized.contains("center"))
    }

    runtime.hasFollowInput = followName != null
    runtime.hasCenterInput = centerName != null
    runtime.hasNoCenterInput = runtime.noCenterInputName != null
    runtime.followInputName = followName ?: RIVE_INPUT_EYES_FOLLOW
    runtime.centerInputName = centerName ?: RIVE_INPUT_EYES_CENTER
    runtime.trackingInputsResolved = true
}

private fun RiveAnimationView.ensureTrackingStateMachine(
    runtime: RiveInteractiveRuntime,
    stateMachineName: String
) {
    if (runtime.activeTrackingStateMachine == stateMachineName) return
    runCatching { stop() }
    runCatching { play(stateMachineName, isStateMachine = true) }
    runtime.activeTrackingStateMachine = stateMachineName
    runtime.followEnabled = null
    runtime.centerEnabled = null
    runtime.noCenterEnabled = null
    runtime.lastLookX = null
    runtime.lastLookY = null
    if (stateMachineName == RIVE_INTERACTIVE_SM_IDLE01) {
        releaseVirtualPointer(runtime)
    }
}

private fun RiveAnimationView.ensureArtboard(
    runtime: RiveInteractiveRuntime,
    artboardName: String
) {
    if (runtime.activeArtboardName == artboardName) return
    releaseVirtualPointer(runtime)
    runCatching { stop() }
    runCatching {
        setRiveResource(
            R.raw.o11y,
            artboardName = artboardName,
            autoplay = false
        )
    }
    runtime.activeArtboardName = artboardName
    runtime.activeTrackingStateMachine = null
    runtime.followEnabled = null
    runtime.centerEnabled = null
    runtime.noCenterEnabled = null
    runtime.trackingInputsResolved = false
    runtime.lastPointerX = -1f
    runtime.lastPointerY = -1f
    runtime.lastLookX = null
    runtime.lastLookY = null
}

private fun RiveAnimationView.updateTrackingMode(
    runtime: RiveInteractiveRuntime,
    follow: Boolean,
    center: Boolean,
    noCenter: Boolean
) {
    if (runtime.hasFollowInput && runtime.followEnabled != follow) {
        runCatching {
            setBooleanState(RIVE_INTERACTIVE_SM_IDLE02, runtime.followInputName, follow)
        }
        runtime.followEnabled = follow
    }
    if (runtime.hasCenterInput && runtime.centerEnabled != center) {
        runCatching {
            setBooleanState(RIVE_INTERACTIVE_SM_IDLE02, runtime.centerInputName, center)
        }
        runtime.centerEnabled = center
    }
    runtime.noCenterInputName?.takeIf { runtime.hasNoCenterInput }?.let { inputName ->
        if (runtime.noCenterEnabled != noCenter) {
            runCatching {
                setBooleanState(RIVE_INTERACTIVE_SM_IDLE02, inputName, noCenter)
            }
            runtime.noCenterEnabled = noCenter
        }
    }
}

private fun RiveAnimationView.pushVirtualPointer(
    runtime: RiveInteractiveRuntime,
    trackedX: Float,
    trackedY: Float
) {
    if (width <= 0 || height <= 0) return
    val x = trackedX * width.toFloat()
    val y = trackedY * height.toFloat()
    if (!runtime.pointerDown) {
        controller.pointerEvent(PointerEvents.POINTER_DOWN, RiveAnimationView.SINGLE_TOUCH_ID, x, y)
        runtime.pointerDown = true
    }
    val shouldMove = runtime.lastPointerX < 0f ||
        runtime.lastPointerY < 0f ||
        kotlin.math.abs(runtime.lastPointerX - x) >= RIVE_POINTER_MOVE_EPS_PX ||
        kotlin.math.abs(runtime.lastPointerY - y) >= RIVE_POINTER_MOVE_EPS_PX
    if (!shouldMove) return
    controller.pointerEvent(PointerEvents.POINTER_MOVE, RiveAnimationView.SINGLE_TOUCH_ID, x, y)
    runtime.lastPointerX = x
    runtime.lastPointerY = y
}

private fun RiveAnimationView.releaseVirtualPointer(runtime: RiveInteractiveRuntime) {
    if (!runtime.pointerDown) return
    val x = if (runtime.lastPointerX >= 0f) runtime.lastPointerX else (width / 2f)
    val y = if (runtime.lastPointerY >= 0f) runtime.lastPointerY else (height * RIVE_DEFAULT_FACE_Y)
    controller.pointerEvent(PointerEvents.POINTER_UP, RiveAnimationView.SINGLE_TOUCH_ID, x, y)
    controller.pointerEvent(PointerEvents.POINTER_EXIT, RiveAnimationView.SINGLE_TOUCH_ID, x, y)
    runtime.pointerDown = false
    runtime.lastPointerX = -1f
    runtime.lastPointerY = -1f
}

private fun RiveAnimationView.pushNumberLook(
    runtime: RiveInteractiveRuntime,
    stateMachineName: String,
    lookX: Float,
    lookY: Float
) {
    val lookXInput = runtime.lookXInputName ?: return
    val lookYInput = runtime.lookYInputName ?: return
    val shouldUpdateX = runtime.lastLookX == null ||
        kotlin.math.abs((runtime.lastLookX ?: lookX) - lookX) >= RIVE_NUMBER_LOOK_EPS
    val shouldUpdateY = runtime.lastLookY == null ||
        kotlin.math.abs((runtime.lastLookY ?: lookY) - lookY) >= RIVE_NUMBER_LOOK_EPS

    if (shouldUpdateX) {
        runCatching {
            setNumberState(stateMachineName, lookXInput, lookX)
        }
        runtime.lastLookX = lookX
    }
    if (shouldUpdateY) {
        runCatching {
            setNumberState(stateMachineName, lookYInput, lookY)
        }
        runtime.lastLookY = lookY
    }
}

private fun RiveAnimationView.startUpsetTransition(
    runtime: RiveInteractiveRuntime,
    nowMs: Long
) {
    // Trigger authored hit on interactive eyes state machine before switching scene.
    runCatching { fireState(RIVE_INTERACTIVE_SM_IDLE02, RIVE_INPUT_HIT) }
    runtime.inUpsetMode = true
    runtime.upsetSwitchAtMs = nowMs + RIVE_HIT_TO_UPSET_DELAY_MS
    runtime.upsetUntilMs = runtime.upsetSwitchAtMs + RIVE_UPSET_STATE_MS
    ensureArtboard(runtime, RIVE_INTERACTIVE_ARTBOARD)
    ensureTrackingStateMachine(runtime, RIVE_INTERACTIVE_SM_IDLE02)
}

private fun RiveAnimationView.fireTapGlitch() {
    runCatching { fireState(RIVE_INTERACTIVE_SM_IDLE01, RIVE_INPUT_HIT) }
    runCatching { fireState(RIVE_INTERACTIVE_SM_IDLE02, RIVE_INPUT_HIT) }
}
@Composable
private fun SettingsPanel(
    modifier: Modifier,
    selectedResolution: String,
    selectedFps: Int,
    serverAddress: String,
    signalingPort: Int,
    espEnabled: Boolean,
    espTrackingEnabled: Boolean,
    espVoiceEnabled: Boolean,
    espHappyEnabled: Boolean,
    espAddress: String,
    espPort: Int,
    isEspDiscoveryRunning: Boolean,
    espDiscoveryStatus: String,
    preferHardwareH264: Boolean,
    animationEngine: AnimationEngine,
    sourceType: VideoSourceType,
    selectedFilePath: String,
    onResolutionSelected: (String) -> Unit,
    onFpsSelected: (Int) -> Unit,
    onServerAddressChanged: (String) -> Unit,
    onSignalingPortChanged: (Int) -> Unit,
    onEspEnabledChanged: (Boolean) -> Unit,
    onEspTrackingEnabledChanged: (Boolean) -> Unit,
    onEspVoiceEnabledChanged: (Boolean) -> Unit,
    onEspHappyEnabledChanged: (Boolean) -> Unit,
    onEspAddressChanged: (String) -> Unit,
    onEspPortChanged: (Int) -> Unit,
    onFindEspClicked: () -> Unit,
    onHardwareEncodingChanged: (Boolean) -> Unit,
    onAnimationEngineSelected: (AnimationEngine) -> Unit,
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
            Text("Настройки", style = MaterialTheme.typography.titleMedium)

            Text("Подключение", style = MaterialTheme.typography.labelMedium)
            OutlinedTextField(
                value = serverAddress,
                onValueChange = onServerAddressChanged,
                label = { Text("Адрес сервера (IP)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = signalingPort.toString(),
                onValueChange = { it.toIntOrNull()?.let(onSignalingPortChanged) },
                label = { Text("Порт signaling") },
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
                Text("ESP master")
                Switch(
                    checked = espEnabled,
                    onCheckedChange = onEspEnabledChanged
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Tracking (bbox)")
                Switch(
                    checked = espTrackingEnabled,
                    onCheckedChange = onEspTrackingEnabledChanged
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Voice commands")
                Switch(
                    checked = espVoiceEnabled,
                    onCheckedChange = onEspVoiceEnabledChanged
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Happy auto blink")
                Switch(
                    checked = espHappyEnabled,
                    onCheckedChange = onEspHappyEnabledChanged
                )
            }
            OutlinedTextField(
                value = espAddress,
                onValueChange = onEspAddressChanged,
                label = { Text("Адрес ESP (IP)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = espPort.toString(),
                onValueChange = { it.toIntOrNull()?.let(onEspPortChanged) },
                label = { Text("Порт ESP") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = onFindEspClicked,
                enabled = !isEspDiscoveryRunning,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isEspDiscoveryRunning) "Scanning ESP..." else "Find ESP in current subnet")
            }
            if (espDiscoveryStatus.isNotBlank()) {
                Text(
                    text = espDiscoveryStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "Endpoint: http://<ESP_IP>:<PORT>/blink",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text("Разрешение", style = MaterialTheme.typography.labelMedium)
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
                Text("Аппаратный H.264")
                Switch(
                    checked = preferHardwareH264,
                    onCheckedChange = onHardwareEncodingChanged
                )
            }

            Text("Анимации бота", style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = animationEngine == AnimationEngine.LOTTIE,
                    onClick = { onAnimationEngineSelected(AnimationEngine.LOTTIE) }
                )
                Text("Lottie (текущий)")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = animationEngine == AnimationEngine.RIVE,
                    onClick = { onAnimationEngineSelected(AnimationEngine.RIVE) }
                )
                Text("Rive (011y)")
            }

            Text("Источник видео", style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = sourceType == VideoSourceType.CAMERA,
                    onClick = { onSourceSelected(VideoSourceType.CAMERA) }
                )
                Text("Камера")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = sourceType == VideoSourceType.VIDEO_FILE,
                    onClick = { onSourceSelected(VideoSourceType.VIDEO_FILE) }
                )
                Text("Файл из галереи")
            }
            if (sourceType == VideoSourceType.VIDEO_FILE) {
                OutlinedButton(onClick = onPickFile) {
                    Text("Выбрать из галереи")
                }
                Text(
                    text = if (selectedFilePath.isBlank()) "Файл не выбран" else selectedFilePath,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
