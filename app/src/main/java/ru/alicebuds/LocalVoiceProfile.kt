package ru.alicebuds

import android.content.Context
import org.json.JSONArray
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Experimental on-device speaker profile.
 * This is a lightweight acoustic fingerprint, not a security-grade biometric.
 * It never records or uploads audio: only a compact feature vector is stored.
 */
object LocalVoiceProfile {
    private const val PREFS = "alice_voice_profile"
    private const val KEY_PROFILE = "profile_v1"
    private const val SAMPLE_COUNT = 4
    private val pending = mutableListOf<FloatArray>()
    @Volatile private var enrolling = false

    enum class EnrollmentResult { NOT_ENROLLING, COLLECTED, COMPLETE, INVALID }

    @Synchronized
    fun startEnrollment() {
        pending.clear()
        enrolling = true
    }

    fun isEnrolling(): Boolean = enrolling

    @Synchronized
    fun enrollmentCount(): Int = pending.size

    fun hasProfile(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(KEY_PROFILE)

    @Synchronized
    fun addEnrollmentSample(context: Context, pcm: ByteArray): EnrollmentResult {
        if (!enrolling) return EnrollmentResult.NOT_ENROLLING
        val feature = extractFeatures(pcm) ?: return EnrollmentResult.INVALID
        pending.add(feature)
        if (pending.size < SAMPLE_COUNT) return EnrollmentResult.COLLECTED
        val average = FloatArray(feature.size)
        pending.forEach { vector -> for (i in average.indices) average[i] += vector[i] / pending.size }
        normalize(average)
        val json = JSONArray()
        average.forEach { json.put(it.toDouble()) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_PROFILE, json.toString()).apply()
        pending.clear()
        enrolling = false
        return EnrollmentResult.COMPLETE
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PROFILE).apply()
        synchronized(this) { pending.clear(); enrolling = false }
    }

    fun isLikelyOwner(context: Context, pcm: ByteArray): Boolean {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PROFILE, null) ?: return true
        val reference = try {
            val json = JSONArray(saved)
            FloatArray(json.length()) { json.getDouble(it).toFloat() }
        } catch (_: Exception) { return false }
        val current = extractFeatures(pcm) ?: return false
        if (reference.size != current.size) return false
        var dot = 0f
        for (i in reference.indices) dot += reference[i] * current[i]
        // Deliberately conservative; environmental noise can still cause false rejects.
        return dot >= 0.90f
    }

    private fun extractFeatures(pcm: ByteArray): FloatArray? {
        val samples = ShortArray(pcm.size / 2) { i ->
            ((pcm[i * 2 + 1].toInt() shl 8) or (pcm[i * 2].toInt() and 0xff)).toShort()
        }
        if (samples.size < 6400) return null // Ignore very short/noisy fragments.
        val frameSize = 400
        val hop = 160
        val fftSize = 512
        val bands = 20
        val coefficients = 13
        val totals = FloatArray(coefficients)
        var frames = 0
        val real = DoubleArray(fftSize)
        val imag = DoubleArray(fftSize)
        var offset = 0
        while (offset + frameSize <= samples.size) {
            java.util.Arrays.fill(real, 0.0)
            java.util.Arrays.fill(imag, 0.0)
            var energy = 0.0
            for (i in 0 until frameSize) {
                val value = samples[offset + i].toDouble() / 32768.0
                energy += value * value
                real[i] = value * (0.5 - 0.5 * cos(2.0 * PI * i / (frameSize - 1)))
            }
            if (energy > 0.00002) {
                fft(real, imag)
                val bandEnergy = DoubleArray(bands)
                val maxBin = fftSize / 2
                for (b in 0 until bands) {
                    val low = max(2, (2.0 * Math.pow(maxBin / 2.0, b.toDouble() / bands)).toInt())
                    val high = max(low + 1, (2.0 * Math.pow(maxBin / 2.0, (b + 1.0) / bands)).toInt())
                    var sum = 0.0
                    for (k in low until minOf(high, maxBin)) sum += real[k] * real[k] + imag[k] * imag[k]
                    bandEnergy[b] = ln(sum + 1e-10)
                }
                for (c in 0 until coefficients) {
                    var value = 0.0
                    for (b in 0 until bands) value += bandEnergy[b] * cos(PI * c * (b + 0.5) / bands)
                    totals[c] += value.toFloat()
                }
                frames++
            }
            offset += hop
        }
        if (frames < 8) return null
        for (i in totals.indices) totals[i] /= frames
        // Discard overall loudness and normalize the cepstral shape.
        totals[0] = 0f
        normalize(totals)
        return totals
    }

    private fun normalize(vector: FloatArray) {
        var norm = 0.0
        vector.forEach { norm += it.toDouble() * it }
        val scale = sqrt(norm).toFloat()
        if (scale > 1e-8f) for (i in vector.indices) vector[i] /= scale
    }

    private fun fft(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var length = 2
        while (length <= n) {
            val angle = -2.0 * PI / length
            val wLenR = cos(angle)
            val wLenI = kotlin.math.sin(angle)
            var start = 0
            while (start < n) {
                var wr = 1.0
                var wi = 0.0
                for (k in 0 until length / 2) {
                    val even = start + k
                    val odd = even + length / 2
                    val tr = real[odd] * wr - imag[odd] * wi
                    val ti = real[odd] * wi + imag[odd] * wr
                    real[odd] = real[even] - tr
                    imag[odd] = imag[even] - ti
                    real[even] += tr
                    imag[even] += ti
                    val nextWr = wr * wLenR - wi * wLenI
                    wi = wr * wLenI + wi * wLenR
                    wr = nextWr
                }
                start += length
            }
            length = length shl 1
        }
    }
}
