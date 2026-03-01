package com.ancher.vision.camera

import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
class CameraManager @Inject constructor(
    @ApplicationContext private val context: Context,
    val frameProcessor: FrameProcessor
) {
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private var cameraProvider: ProcessCameraProvider? = null
    private var previewUseCase: Preview? = null

    /** Single-thread executor for ImageAnalysis — matches WebRTC's expected delivery. */
    private val analysisExecutor = Executors.newSingleThreadExecutor()

    suspend fun start(
        config: CameraConfig,
        lifecycleOwner: LifecycleOwner,
        surfaceProvider: Preview.SurfaceProvider? = null
    ) {
        val provider = getOrAwaitProvider()

        val selector = CameraSelector.Builder()
            .requireLensFacing(config.lensFacing)
            .build()

        previewUseCase = Preview.Builder()
            .setTargetResolution(config.resolution)
            .build()
            .also { preview -> surfaceProvider?.let { preview.setSurfaceProvider(it) } }

        val analysisUseCase = ImageAnalysis.Builder()
            .setTargetResolution(config.resolution)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
            .also { it.setAnalyzer(analysisExecutor, frameProcessor::process) }

        provider.unbindAll()
        provider.bindToLifecycle(
            lifecycleOwner,
            selector,
            previewUseCase!!,
            analysisUseCase
        )
        _isRunning.value = true
    }

    /** Attach or swap a preview surface without restarting the pipeline. */
    fun attachPreview(surfaceProvider: Preview.SurfaceProvider) {
        previewUseCase?.setSurfaceProvider(surfaceProvider)
    }

    fun stop() {
        cameraProvider?.unbindAll()
        _isRunning.value = false
    }

    fun release() {
        stop()
        analysisExecutor.shutdown()
    }

    private suspend fun getOrAwaitProvider(): ProcessCameraProvider {
        cameraProvider?.let { return it }
        return suspendCancellableCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    runCatching { cont.resume(future.get()) }
                        .onFailure { cont.resumeWithException(it) }
                },
                ContextCompat.getMainExecutor(context)
            )
        }.also { cameraProvider = it }
    }
}
