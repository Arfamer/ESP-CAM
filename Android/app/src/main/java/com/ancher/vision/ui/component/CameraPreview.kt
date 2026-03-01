package com.ancher.vision.ui.component

import androidx.camera.core.Preview
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Thin Compose wrapper around [PreviewView].
 * Calls [onSurfaceProvider] once the view is attached so the caller can
 * hand the surface provider to [CameraManager] / [Preview.setSurfaceProvider].
 */
@Composable
fun CameraPreview(
    modifier: Modifier = Modifier,
    onSurfaceProvider: (Preview.SurfaceProvider) -> Unit
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            PreviewView(context).apply {
                implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                scaleType = PreviewView.ScaleType.FILL_CENTER
                post { onSurfaceProvider(surfaceProvider) }
            }
        }
    )
}
