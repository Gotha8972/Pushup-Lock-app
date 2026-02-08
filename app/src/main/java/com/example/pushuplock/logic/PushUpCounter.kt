package com.example.pushuplock.logic

import android.util.Log

class PushUpCounter(private val onCountUpdate: (Int) -> Unit) {

    private enum class State {
        UP, DOWN
    }

    private var currentState = State.UP
    private var lastStateChangeTime = 0L
    private val COOLDOWN_MS = 300
    
    // Thresholds
    private val UP_ANGLE_THRESHOLD = 160.0
    private val DOWN_ANGLE_THRESHOLD = 90.0

    fun processAngle(angle: Double) {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastStateChangeTime < COOLDOWN_MS) return

        when (currentState) {
            State.UP -> {
                if (angle < DOWN_ANGLE_THRESHOLD) {
                    currentState = State.DOWN
                    lastStateChangeTime = currentTime
                    Log.d("PushUpCounter", "State changed to DOWN (Angle: $angle)")
                }
            }
            State.DOWN -> {
                if (angle > UP_ANGLE_THRESHOLD) {
                    currentState = State.UP
                    lastStateChangeTime = currentTime
                    // Count completed
                    onCountUpdate(1) // Increment by 1
                    Log.d("PushUpCounter", "State changed to UP (Angle: $angle) - REP COMPLETED")
                }
            }
        }
    }

    companion object {
        fun calculateAngle(
            shoulderX: Float, shoulderY: Float,
            elbowX: Float, elbowY: Float,
            wristX: Float, wristY: Float
        ): Double {
            // Vector BA (Elbow -> Shoulder)
            val baX = shoulderX - elbowX
            val baY = shoulderY - elbowY
            
            // Vector BC (Elbow -> Wrist)
            val bcX = wristX - elbowX
            val bcY = wristY - elbowY

            val dotProduct = (baX * bcX) + (baY * bcY)
            val magnitudeBA = Math.sqrt((baX * baX + baY * baY).toDouble())
            val magnitudeBC = Math.sqrt((bcX * bcX + bcY * bcY).toDouble())

            val cosineAngle = dotProduct / (magnitudeBA * magnitudeBC)
            
            // Clamp value to -1.0 to 1.0 to avoid NaN errors with acos
            val clampedCosine = Math.max(-1.0, Math.min(1.0, cosineAngle))
            
            val angleRad = Math.acos(clampedCosine)
            return Math.toDegrees(angleRad)
        }
    }
}
