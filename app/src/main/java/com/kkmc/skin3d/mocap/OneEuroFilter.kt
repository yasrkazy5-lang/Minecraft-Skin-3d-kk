package com.kkmc.skin3d.mocap

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp

/**
 * One Euro filter (Casiez et al. 2012): low latency for fast moves and strong smoothing when still.
 * Used on every tracked channel to remove jitter without adding visible lag.
 */
class OneEuroFilter(
    var minCutoff: Float = 1.6f,
    var beta: Float = 0.03f,
    var dCutoff: Float = 1.0f,
) {
    var hasValue = false
        private set
    private var xPrev = 0f
    private var dxPrev = 0f

    private fun alpha(cutoff: Float, dt: Float): Float {
        val tau = 1f / (2f * PI.toFloat() * cutoff)
        return 1f / (1f + tau / dt)
    }

    fun reset(value: Float) {
        hasValue = true
        xPrev = value
        dxPrev = 0f
    }

    fun filter(value: Float, dt: Float): Float {
        if (!hasValue) {
            reset(value)
            return value
        }
        val d = maxOf(dt, 1e-4f)
        val dx = (value - xPrev) / d
        val aD = alpha(dCutoff, d)
        val edx = aD * dx + (1f - aD) * dxPrev
        val cutoff = minCutoff + beta * abs(edx)
        val a = alpha(cutoff, d)
        val x = a * value + (1f - a) * xPrev
        xPrev = x
        dxPrev = edx
        return x
    }

    fun value(): Float = xPrev

    /** Snaps the filter to a new value (used when tracking recovers so it does not glide from stale data). */
    fun snap(value: Float) {
        xPrev = value
        dxPrev = 0f
        hasValue = true
    }

    companion object {
        /** Exponential smoothing step. */
        fun ema(current: Float, target: Float, rate: Float, dt: Float): Float {
            val k = 1f - exp(-rate * dt)
            return current + (target - current) * k
        }
    }
}

/** Named collection of filters for all avatar channels. */
class PoseFilters {
    private val filters = HashMap<String, OneEuroFilter>()

    fun filter(name: String, value: Float, dt: Float): Float =
        filters.getOrPut(name) { OneEuroFilter() }.filter(value, dt)

    /** Blend a value towards [target] at a fixed [rate]; used for estimated (currently hidden) joints. */
    fun relax(name: String, target: Float, rate: Float, dt: Float): Float {
        val f = filters.getOrPut(name) { OneEuroFilter() }
        val cur = if (f.hasValue) f.value() else target
        val v = OneEuroFilter.ema(cur, target, rate, dt)
        f.snap(v)
        return v
    }

    fun snap(name: String, value: Float) {
        filters.getOrPut(name) { OneEuroFilter() }.snap(value)
    }

    fun value(name: String): Float? = filters[name]?.takeIf { it.hasValue }?.value()

    fun reset() = filters.clear()
}
