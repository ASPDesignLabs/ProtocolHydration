package com.snakesan.protocolhydration

object HydrationMath {

    data class HydrationTelemetry(
        val expectedMl: Int,
        val actualMl: Int,
        val driftMl: Int,
        val driftPercentage: Float, // 0.0 to 1.0+
        val isCriticalDrift: Boolean // Exceeds 20% of daily target
    )

    fun calculateTelemetry(
        currentMins: Int,
        hydrationCount: Int,
        hydrationTargetMl: Float,
        activeStartHour: Float,
        activeEndHour: Float
    ): HydrationTelemetry {
        val actualMl = hydrationCount * 250
        val targetInt = hydrationTargetMl.toInt()
        
        val startMins = activeStartHour.toInt() * 60
        val endMins = activeEndHour.toInt() * 60

        val expectedMl = when {
            currentMins < startMins -> 0
            currentMins > endMins -> targetInt
            else -> {
                val totalActive = endMins - startMins
                val elapsedActive = currentMins - startMins
                (targetInt * elapsedActive) / totalActive
            }
        }

        // Positive number means falling behind. Negative means ahead of schedule.
        val driftMl = expectedMl - actualMl 
        
        // 20% of the daily target is our critical threshold
        val maxAllowedDrift = targetInt * 0.20f 
        
        // Coerce to 0 so we only show drift if they are *behind* schedule
        val standardizedDrift = driftMl.coerceAtLeast(0).toFloat()
        val driftPercentage = standardizedDrift / maxAllowedDrift

        return HydrationTelemetry(
            expectedMl = expectedMl,
            actualMl = actualMl,
            driftMl = driftMl,
            driftPercentage = driftPercentage,
            isCriticalDrift = driftPercentage >= 1.0f
        )
    }
}
