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
    private val similarityThreshold = 0.80

    fun hasVoiceprint(): Boolean = prefs.contains("owner_vector")

    @SuppressLint("MissingPermission")
    fun recordAndExtractVector(durationMs: Int = 2200): DoubleArray? {
        val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) return null
        val total = sampleRate * durationMs / 1000
        val samples = ShortArray(total)
        val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, total * 2))
        if (recorder.state != AudioRecord.STATE_INITIALIZED) { recorder.release(); return null }
        return try {
            recorder.startRecording()
            var count = 0
            while (count < total) {
                val n = recorder.read(samples, count, total - count)
                if (n <= 0) break
                count += n
            }
            recorder.stop()
            if (count < sampleRate / 2) null else features(samples, count)
        } catch (_: Exception) {
            null
        } finally {
            recorder.release()
        }
    }

    fun enrollSample(durationMs: Int = 10000, onResult: (Boolean, Int) -> Unit) {
        Thread {
            val vector = recordAndExtractVector(durationMs)
            if (vector == null) {
                onResult(false, prefs.getInt("sample_count", 0))
                return@Thread
            }
            val old = loadVector()
            val count = prefs.getInt("sample_count", 0)
            val merged = if (old != null && old.size == vector.size && count > 0) {
                DoubleArray(vector.size) { i -> (old[i] * count + vector[i]) / (count + 1) }
            } else vector
            prefs.edit()
                .putString("owner_vector", normalize(merged).joinToString(","))
                .putInt("sample_count", count + 1)
                .apply()
            onResult(true, count + 1)
        }.start()
    }

    fun verifyVoice(candidate: DoubleArray): Boolean {
        val owner = loadVector() ?: return false
        return owner.size == candidate.size && cosine(owner, candidate) >= similarityThreshold
    }

    private fun features(data: ShortArray, count: Int): DoubleArray {
        val result = DoubleArray(featureBands)
        val frame = count / featureBands
        if (frame < 2) return result
        for (band in 0 until featureBands) {
            val start = band * frame
            val end = minOf(start + frame, count)
            var energy = 0.0
            var crossings = 0.0
            for (i in start until end) {
                energy += abs(data[i] / 32768.0)
                if (i > start && ((data[i - 1] >= 0 && data[i] < 0) || (data[i - 1] < 0 && data[i] >= 0))) crossings++
            }
            val length = (end - start).toDouble()
            result[band] = energy / length * 0.6 + crossings / length * 0.4
        }
        return normalize(result)
    }

    private fun normalize(values: DoubleArray): DoubleArray {
        val norm = sqrt(values.sumOf { it * it })
        return if (norm == 0.0) values else DoubleArray(values.size) { values[it] / norm }
    }

    private fun cosine(a: DoubleArray, b: DoubleArray): Double {
        var dot = 0.0
        var aa = 0.0
        var bb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            aa += a[i] * a[i]
            bb += b[i] * b[i]
        }
        val denom = sqrt(aa) * sqrt(bb)
        return if (denom == 0.0) 0.0 else dot / denom
    }

    private fun loadVector(): DoubleArray? {
        val raw = prefs.getString("owner_vector", null) ?: return null
        val values = raw.split(",").mapNotNull { it.toDoubleOrNull() }
        return if (values.size == featureBands) values.toDoubleArray() else null
    }
}
