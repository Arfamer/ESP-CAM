package com.ancher.vision.camera

import android.util.Size
import androidx.camera.core.CameraSelector

data class CameraConfig(
    val resolution: Size = Size(1280, 720),
    val fps: Int = 30,
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
)
