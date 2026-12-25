package ru.alicebuds

import android.content.Context
import org.json.JSONArray
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt

/** Experimental local acoustic profile; not secure biometric authentication. */
object LocalVoiceProfile {
    private const val PREFS = "alice_voice_profile"
    private const val KEY_PROFILE = "profile_v1"
    private const val SAMPLE_COUNT = 4
    private val pending = mutableListOf<FloatArray>()
    @Volatile private var enrolling = false

    enum class EnrollmentResult { NOT_ENROLLING, COLLECTED, COMPLETE, INVALID }

    @Synchronized fun startEnrollment() { pending.clear(); enrolling = true }
    fun isEnrolling(): Boolean = enrolling
    @Synchronized fun enrollmentCount(): Int = pending.size
    fun hasProfile(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(KEY_PROFILE)

    @Synchronized
    fun addEnrollmentSample(context: Context, pcm: ByteArray): EnrollmentResult {
        if (!enrolling) return EnrollmentResult.NOT_ENROLLING
        val feature = extractFeatures(pcm) ?: return EnrollmentResult.INVALID
        pending.add(feature)
        if (pending.size < SAMPLE_COUNT) return EnrollmentResult.COLLECTED
        val profiles = JSONArray()
        pending.forEach { vector ->
            val item = JSONArray()
            vector.forEach { item.put(it.toDouble()) }
            profiles.put(item)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PROFILE, profiles.toString()).apply()
        pending.clear()
        enrolling = false
        return EnrollmentResult.COMPLETE
    }

    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PROFILE).apply()
        pending.clear()
        enrolling = false
    }

    fun isLikelyOwner(context: Context, pcm: ByteArray): Boolean {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PROFILE, null) ?: return true
        val references = try {
            val profiles = JSONArray(saved)
            (0 until profiles.length()).map { index ->
                val row = profiles.getJSONArray(index)
                FloatArray(row.length()) { row.getDouble(it).toFloat() }
            }
        } catch (_: Exception) { return false }
        val current = extractFeatures(pcm) ?: return false
        var best = -1f
        for (reference in references) {
            if (reference.size != current.size) continue
            var dot = 0f
            for (i in reference.indices) dot += reference[i] * current[i]
            if (dot > best) best = dot
        }
        return best >= 0.90f
    }

    // Lightweight spectral fingerprint for 16 kHz mono PCM16.
    private fun extractFeatures(pcm: ByteArray): FloatArray? {
        val sampleCount = pcm.size / 2
        if (sampleCount < 6400) return null
        val samples = FloatArray(sampleCount) { index ->
            val low = pcm[index * 2].toInt() and 0xff
            val high = pcm[index * 2 + 1].toInt()
            ((high shl 8) or low).toShort().toFloat() / 32768f
        }
        val frameSize = 512
        val hop = 256
        val bands = 24
        val sums = FloatArray(bands)
        var frames = 0
        var offset = 0
        while (offset + frameSize <= samples.size) {
            var frameEnergy = 0f
            for (i in 0 until frameSize) frameEnergy += samples[offset + i] * samples[offset + i]
            if (frameEnergy / frameSize > 0.000015f) {
                for (band in 0 until bands) {
                    val frequency = 100.0 + band * (3800.0 / (bands - 1))
                    val coefficient = 2.0 * cos(2.0 * PI * frequency / 16000.0)
                    var q1 = 0.0
                    var q2 = 0.0
                    for (i in 0 until frameSize) {
                        val window = 0.5 - 0.5 * cos(2.0 * PI * i / (frameSize - 1))
                        val q0 = samples[offset + i] * window + coefficient * q1 - q2
                        q2 = q1
                        q1 = q0
                    }
                    val power = (q1 * q1 + q2 * q2 - coefficient * q1 * q2).coerceAtLeast(1e-12)
                    sums[band] += ln(power).toFloat()
                }
                frames++
            }
            offset += hop
        }
        if (frames == 0) return null
        var norm = 0.0
        for (i in sums.indices) {
            sums[i] /= frames
            norm += sums[i] * sums[i]
        }
        val magnitude = sqrt(norm).toFloat()
        if (magnitude < 1e-6f) return null
        return FloatArray(bands) { sums[it] / magnitude }
    }
}
