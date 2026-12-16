package com.shamle.chemphotojournal.core.camera

import kotlin.math.abs

/** Quick zoom chips (0.6×, 1×, 2×, 5×, 10×) limited to what the current lens supports. */
object ZoomSteps {
    private val CANDIDATES = listOf(1f, 2f, 3f, 5f, 10f)

    fun forRange(minRatio: Float, maxRatio: Float, maxChips: Int = 4): List<Float> {
        if (maxRatio <= 0f || minRatio <= 0f || maxRatio < minRatio) return emptyList()
        val steps = mutableListOf<Float>()
        // Ultra-wide: offer the widest setting when the lens goes below 1×.
        if (minRatio < 0.95f) steps += roundTenth(minRatio)
        CANDIDATES.filter { it >= minRatio - 0.001f && it <= maxRatio + 0.001f }.forEach { steps += it }
        val distinct = steps.distinct()
        return if (distinct.size <= maxChips) distinct else {
            // Keep the widest, 1× and the largest steps that fit.
            val head = distinct.filter { it <= 1f }
            val rest = distinct.filter { it > 1f }
            head + rest.takeLast((maxChips - head.size).coerceAtLeast(0))
        }
    }

    /** "0.6×", "1×", "2.5×". */
    fun label(ratio: Float): String {
        val r = roundTenth(ratio)
        return if (abs(r - r.toInt()) < 0.05f) "${r.toInt()}×" else "$r×"
    }

    /** The chip that matches the live ratio, if any. */
    fun selected(steps: List<Float>, current: Float): Float? = steps.firstOrNull { abs(it - current) < 0.05f }

    private fun roundTenth(v: Float): Float = Math.round(v * 10f) / 10f
}
