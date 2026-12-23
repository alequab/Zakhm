package app.zakhm.core

import kotlin.math.sqrt

/** Average of the samples in a time window. */
class WindowStats(
    val count: Int,
    val spanSeconds: Double,
    val meanForce: Vec3,
    val meanGyro: Vec3,
    val meanSpeed: Double,
    val forceStd: Double,
    val gyroStd: Double,
)

/**
 * Ring buffer of recent IMU samples.
 *
 * GPS fixes arrive late, so matching a fix to what the IMU saw at the fix's own
 * timestamp needs the last few seconds of data.
 */
class SampleHistory(private val capacity: Int = 4096) {
    private val times = DoubleArray(capacity)
    private val speeds = DoubleArray(capacity)
    private val integrals = DoubleArray(capacity)

    /**
     * Force, gyro, calm force and calm gyro, three numbers each. Plain numbers, not [Vec3]s:
     * the stop and hand checks walk hundreds of samples many times a second, and an object
     * for each step kept the garbage collector busy the whole drive.
     */
    private val values = DoubleArray(capacity * STRIDE)
    private val sums = DoubleArray(STRIDE)
    private var head = 0
    private var size = 0

    /** [calmForce] and [calmGyro] have engine vibration filtered out, and are what the deviations measure. */
    fun add(time: Double, force: Vec3, gyro: Vec3, speed: Double, calmForce: Vec3 = force, calmGyro: Vec3 = gyro, integral: Double = speed) {
        times[head] = time
        speeds[head] = speed
        integrals[head] = integral
        put(FORCE, force)
        put(GYRO, gyro)
        put(CALM_FORCE, calmForce)
        put(CALM_GYRO, calmGyro)
        head = (head + 1) % capacity
        if (size < capacity) size++
    }

    private fun put(field: Int, v: Vec3) {
        val at = head * STRIDE + field
        values[at] = v.x
        values[at + 1] = v.y
        values[at + 2] = v.z
    }

    fun clear() {
        head = 0
        size = 0
    }

    private fun indexFromNewest(i: Int) = (head - 1 - i + 2 * capacity) % capacity

    /** The stored speed nearest to [time], or null when no sample is that old. */
    fun speedAt(time: Double): Double? = nearest(speeds, time)

    /** The same for the plain sum of the forward acceleration; only its changes mean anything. */
    fun integralAt(time: Double): Double? = nearest(integrals, time)

    private fun nearest(series: DoubleArray, time: Double): Double? {
        for (i in 0 until size) {
            val idx = indexFromNewest(i)
            if (times[idx] <= time) {
                if (i == 0) return series[idx]
                val newer = indexFromNewest(i - 1)
                return if (time - times[idx] < times[newer] - time) series[idx] else series[newer]
            }
        }
        return null
    }

    /** Statistics for samples with `from <= time <= to`, or null when there are none. */
    fun window(from: Double, to: Double): WindowStats? {
        var n = 0
        var speed = 0.0
        sums.fill(0.0)
        var oldest = Double.NaN
        var newest = Double.NaN
        for (i in 0 until size) {
            val idx = indexFromNewest(i)
            val t = times[idx]
            if (t > to) continue
            if (t < from) break
            if (n == 0) newest = t
            oldest = t
            val at = idx * STRIDE
            for (k in 0 until STRIDE) sums[k] += values[at + k]
            speed += speeds[idx]
            n++
        }
        if (n == 0) return null

        val share = 1.0 / n
        for (k in 0 until STRIDE) sums[k] *= share
        var forceVar = 0.0
        var gyroVar = 0.0
        for (i in 0 until size) {
            val idx = indexFromNewest(i)
            val t = times[idx]
            if (t > to) continue
            if (t < from) break
            val at = idx * STRIDE
            forceVar += squaredDistance(at + CALM_FORCE, CALM_FORCE)
            gyroVar += squaredDistance(at + CALM_GYRO, CALM_GYRO)
        }
        return WindowStats(
            count = n,
            spanSeconds = newest - oldest,
            meanForce = mean(FORCE),
            meanGyro = mean(GYRO),
            meanSpeed = speed / n,
            forceStd = sqrt(forceVar / n),
            gyroStd = sqrt(gyroVar / n),
        )
    }

    private fun mean(field: Int) = Vec3(sums[field], sums[field + 1], sums[field + 2])

    private fun squaredDistance(at: Int, field: Int): Double {
        val x = values[at] - sums[field]
        val y = values[at + 1] - sums[field + 1]
        val z = values[at + 2] - sums[field + 2]
        return x * x + y * y + z * z
    }

    private companion object {
        const val FORCE = 0
        const val GYRO = 3
        const val CALM_FORCE = 6
        const val CALM_GYRO = 9
        const val STRIDE = 12
    }
}
