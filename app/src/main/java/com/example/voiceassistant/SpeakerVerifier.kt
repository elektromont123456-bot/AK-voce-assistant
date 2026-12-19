package com.example.voiceassistant

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.abs
import kotlin.math.sqrt

class SpeakerVerifier(context: Context) {

    private val prefs = context.getSharedPreferences("voice_profile", Context.MODE_PRIVATE)
    private val sampleRate = 16000
    private val featureBands = 24
    // Откалибруйте под свой микрофон: 0.78–0.88
    private val similarityThreshold = 0.80

    fun hasVoiceprint(): Boolean = prefs.contains("owner_vector")

    @SuppressLint("MissingPermission")
    fun recordAndExtractVector(durationMs: Int = 2200): DoubleArray? {
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null

        val totalSamples = (sampleRate * durationMs) / 1000
        val buffer = ShortArray(totalSamples)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf.coerceAtLeast(totalSamples * 2)
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return null
        }

        return try {
            recorder.startRecording()
            var readTotal = 0
            while (readTotal < totalSamples) {
                val read = recorder.read(buffer, readTotal, totalSamples - readTotal)
                if (read <= 0) break
                readTotal += read
            }
            recorder.stop()
            if (readTotal < sampleRate / 2) return null
            extractAcousticFeatures(buffer, readTotal)
        } catch (_: Exception) {
            null
        } finally {
            recorder.release()
        }
    }

    fun enrollSample(onResult: (Boolean, Int) -> Unit) {
        Thread {
            val vec = recordAndExtractVector(2500)
            if (vec == null) {
                onResult(false, sampleCount())
                return@Thread
            }
            val current = loadVector()
            val count = sampleCount()
            val merged = if (current != null && current.size == vec.size && count > 0) {
                DoubleArray(vec.size) { i -> (current[i] * count + vec[i]) / (count + 1) }
            } else {
                vec
            }
            val normMerged = normalize(merged)
            prefs.edit()
                .putString("owner_vector", normMerged.joinToString(","))
                .putInt("sample_count", count + 1)
                .apply()
            onResult(true, count + 1)
        }.start()
    }

    fun verifyVoice(candidate: DoubleArray): Boolean {
        val owner = loadVector() ?: return false
        if (owner.size != candidate.size) return false
        return cosineSimilarity(owner, candidate) >= similarityThreshold
    }

    private fun sampleCount(): Int = prefs.getInt("sample_count", 0)

    private fun extractAcousticFeatures(samples: ShortArray, count: Int): DoubleArray {
        val features = DoubleArray(featureBands)
        val frameSize = count / featureBands
        if (frameSize <= 1) return features

        for (b in 0 until featureBands) {
            val start = b * frameSize
            val end = (start + frameSize).coerceAtMost(count)
            var energy = 0.0
            var zcr = 0.0

            for (i in start until end) {
                val v = samples[i] / 32768.0
                energy += abs(v)
                if (i > start) {
                    val prev = samples[i - 1]
                    val curr = samples[i]
                    if ((prev >= 0 && curr < 0) || (prev < 0 && curr >= 0)) {
                        zcr += 1.0
                    }
                }
            }
            val len = (end - start).toDouble()
            features[b] = (energy / len) * 0.6 + (zcr / len) * 0.4
        }
        return normalize(features)
    }

    private fun normalize(vec: DoubleArray): DoubleArray {
        var sumSq = 0.0
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq)
        if (norm == 0.0) return vec
        return DoubleArray(vec.size) { vec[it] / norm }
    }

    private fun cosineSimilarity(a: DoubleArray, b: DoubleArray): Double {
        var dot = 0.0
        var magA = 0.0
        var magB = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            magA += a[i] * a[i]
            magB += b[i] * b[i]
        }
        val denom = sqrt(magA) * sqrt(magB)
        return if (denom == 0.0) 0.0 else dot / denom
    }

    private fun loadVector(): DoubleArray? {
        val raw = prefs.getString("owner_vector", null) ?: return null
        val parts = raw.split(",").mapNotNull { it.toDoubleOrNull() }
        return if (parts.size == featureBands) parts.toDoubleArray() else null
    }
}
