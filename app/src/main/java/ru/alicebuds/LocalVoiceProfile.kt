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
        val profiles = JSONArray()
        pending.forEach { vector ->
            val item = JSONArray()
            vector.forEach { item.put(it.toDouble()) }
            profiles.put(item)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_PROFILE, profiles.toString()).apply()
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
        // Experimental threshold; this must not be used as authentication for sensitive actions.
        return best >= 0.90f
