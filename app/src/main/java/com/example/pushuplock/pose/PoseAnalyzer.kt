package com.example.pushuplock.pose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.pushuplock.logic.PushUpCounter
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker.PoseLandmarkerOptions
import java.util.concurrent.Executor
import java.util.concurrent.Executors

class PoseAnalyzer(
    private val context: Context,
    private val pushUpCounter: PushUpCounter
) : ImageAnalysis.Analyzer {

    private var poseLandmarker: PoseLandmarker? = null
    private val executor: Executor = Executors.newSingleThreadExecutor()

    init {
        setupPoseLandmarker()
    }

    private fun setupPoseLandmarker() {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("pose_landmarker_full.task") 
            .build()

        val options = PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setResultListener { result, image -> 
                // Handle result
                result.landmarks().firstOrNull()?.let { landmarks ->
                    // 11 = left shoulder, 13 = left elbow, 15 = left wrist
                    if (landmarks.size > 15) {
                        val shoulder = landmarks[11]
                        val elbow = landmarks[13]
                        val wrist = landmarks[15]

                        // Visibility check (optional threshold e.g. 0.5)
                        if (shoulder.presence().orElse(0f) > 0.5f &&
                            elbow.presence().orElse(0f) > 0.5f &&
                            wrist.presence().orElse(0f) > 0.5f
                        ) {
                             val angle = PushUpCounter.calculateAngle(
                                shoulder.x(), shoulder.y(),
                                elbow.x(), elbow.y(),
                                wrist.x(), wrist.y()
                            )
                            pushUpCounter.processAngle(angle)
                        }
                    }
                }
            }
            .setErrorListener { error ->
                Log.e("PoseAnalyzer", "MediaPipe Error: ${error.message}")
            }
            .build()

        try {
            poseLandmarker = PoseLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            Log.e("PoseAnalyzer", "Failed to create PoseLandmarker: ${e.message}")
        }
    }

    override fun analyze(imageProxy: ImageProxy) {
        val frameTime = SystemClock.uptimeMillis()
        
        // Convert ImageProxy to Bitmap
        // Note: This is an expensive operation, normally we'd want to use MPImage directly if supported smoothly
        // But for simplicity with MediaPipe Tasks Vision 0.10.x, bitmap is easiest.
        val bitmap = imageProxy.toBitmap()
        
        // Rotate if needed
        val matrix = Matrix().apply {
            postRotate(imageProxy.imageInfo.rotationDegrees.toFloat())
        }
        val rotatedBitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        
        val mpImage = BitmapImageBuilder(rotatedBitmap).build()
        
        poseLandmarker?.detectAsync(mpImage, frameTime)
        
        imageProxy.close()
    }
    
    fun close() {
        poseLandmarker?.close()
    }
}
