package com.example.voiceassistant

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.*

/**
 * Local speaker-profile matcher.
 * The user repeats the same phrase during enrollment and each verification.
 * MFCC statistics are used instead of the former amplitude/zero-crossing sketch.
 * This is an acoustic matcher, not a certified anti-spoofing biometric.
 */
class SpeakerVerifier(context: Context) {
 private val prefs = context.getSharedPreferences("voice_profile", Context.MODE_PRIVATE)
 private val sampleRate = 16000
 private val bands = 26
 private val coeffs = 13
 private val threshold = 0.88

 fun hasVoiceprint(): Boolean = prefs.contains("owner_mfcc")
 fun sampleCount(): Int = prefs.getInt("sample_count", 0)

 fun saveVoiceprint(vector: DoubleArray): Boolean {
  if (vector.size != coeffs * 2 || vector.all { !it.isFinite() }) return false
  prefs.edit().putString("owner_mfcc", vector.joinToString(","))
   .putInt("sample_count", sampleCount() + 1).apply()
  return true
 }

 fun deleteVoiceprint() {
  prefs.edit().remove("owner_mfcc").remove("sample_count").apply()
 }

 @SuppressLint("MissingPermission")
 fun recordAndExtractVector(durationMs: Int, onProgress: (Int) -> Unit = {}): DoubleArray? {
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
   var lastSeconds = -1
   while (count < total) {
    val n = recorder.read(samples, count, total - count)
    if (n <= 0) break
    count += n
    val left = ((total - count).coerceAtLeast(0) + sampleRate - 1) / sampleRate
    if (left != lastSeconds) { lastSeconds = left; onProgress(left) }
   }
   recorder.stop()
   if (count < sampleRate / 3) null else {
    val voiced = trimSilence(samples, count)
    if (voiced.size < sampleRate / 4) null else extractMfccStatistics(voiced, voiced.size)
   }
  } catch (_: Exception) { null } finally { recorder.release() }
 }


 fun similarity(candidate: DoubleArray, reference: DoubleArray): Double {
  if (candidate.size != reference.size || candidate.isEmpty()) return 0.0
  var dot=0.0; var aa=0.0; var bb=0.0
  for(i in candidate.indices){dot+=candidate[i]*reference[i];aa+=candidate[i]*candidate[i];bb+=reference[i]*reference[i]}
  val den=kotlin.math.sqrt(aa)*kotlin.math.sqrt(bb)
  return if(den<=1e-12) 0.0 else dot/den
 }
 fun parseVector(raw: String): DoubleArray? {
  val values=raw.split(",").mapNotNull{it.toDoubleOrNull()}
  return if(values.size==26 && values.all{it.isFinite()}) values.toDoubleArray() else null
 }

 fun verifyVoice(candidate: DoubleArray): Boolean {
  val owner = loadVector() ?: return false
  if (candidate.size != owner.size) return false
  return cosine(owner, candidate) >= threshold
 }

 private fun trimSilence(input: ShortArray, count: Int): ShortArray {
  // Exclude silence around short spoken commands.
  val frame = 320
  val energies = ArrayList<Double>()
  var peak = 0.0
  var pos = 0
  while (pos + frame <= count) {
   var sum = 0.0
   for (i in pos until pos + frame) { val v=input[i].toDouble(); sum += v*v }
   val rms = sqrt(sum / frame)
   energies.add(rms)
   if (rms > peak) peak = rms
   pos += frame
  }
  if (energies.isEmpty()) return input.copyOf(count)
  val gate = max(180.0, peak * 0.10)
  val first = energies.indexOfFirst { it >= gate }
  val last = energies.indexOfLast { it >= gate }
  if (first < 0 || last < first) return input.copyOf(count)
  val start = ((first - 5).coerceAtLeast(0)) * frame
  val end = (((last + 6).coerceAtMost(energies.size)) * frame).coerceAtMost(count)
  return input.copyOfRange(start, end)
 }

 private fun extractMfccStatistics(pcm: ShortArray, count: Int): DoubleArray? {
  val frameSize = 400 // 25 ms at 16 kHz
  val hop = 160       // 10 ms
  val fftSize = 512
  val melFilters = makeMelFilters(fftSize)
  val frames = ArrayList<DoubleArray>()
  var start = 0
  while (start + frameSize <= count) {
   val re = DoubleArray(fftSize)
   val im = DoubleArray(fftSize)
   for (i in 0 until frameSize) {
    val hamming = 0.54 - 0.46 * cos(2.0 * PI * i / (frameSize - 1))
    re[i] = (pcm[start + i] / 32768.0) * hamming
   }
   fft(re, im)
   val power = DoubleArray(fftSize / 2 + 1) { i -> re[i] * re[i] + im[i] * im[i] }
   val logMel = DoubleArray(bands)
   for (m in 0 until bands) {
    var energy = 0.0
    val f = melFilters[m]
    for (k in f.indices) energy += power[k] * f[k]
    logMel[m] = ln(max(energy, 1e-10))
   }
   val mfcc = DoubleArray(coeffs)
   for (c in 0 until coeffs) {
    var sum = 0.0
    for (m in 0 until bands) sum += logMel[m] * cos(PI * c * (m + 0.5) / bands)
    mfcc[c] = sum
   }
   frames.add(mfcc)
   start += hop
  }
  if (frames.size < 20) return null
  val mean = DoubleArray(coeffs) { c -> frames.sumOf { it[c] } / frames.size }
  val std = DoubleArray(coeffs) { c ->
   sqrt(frames.sumOf { (it[c] - mean[c]).pow(2) } / frames.size)
  }
  val raw = mean + std
  val norm = sqrt(raw.sumOf { it * it })
  if (norm < 1e-9) return null
  return DoubleArray(raw.size) { raw[it] / norm }
 }

 private fun makeMelFilters(fftSize: Int): Array<DoubleArray> {
  val lowMel = hzToMel(50.0)
  val highMel = hzToMel(7600.0)
  val points = IntArray(bands + 2) { i ->
   val mel = lowMel + (highMel - lowMel) * i / (bands + 1)
   floor((fftSize + 1) * melToHz(mel) / sampleRate).toInt().coerceIn(0, fftSize / 2)
  }
  return Array(bands) { m ->
   DoubleArray(fftSize / 2 + 1) { k ->
    when {
     k < points[m] || k > points[m + 2] -> 0.0
     k <= points[m + 1] -> (k - points[m]).toDouble() / max(1, points[m + 1] - points[m])
     else -> (points[m + 2] - k).toDouble() / max(1, points[m + 2] - points[m + 1])
    }
   }
  }
 }
 private fun hzToMel(hz: Double) = 2595.0 * log10(1.0 + hz / 700.0)
 private fun melToHz(mel: Double) = 700.0 * (10.0.pow(mel / 2595.0) - 1.0)

 private fun fft(re: DoubleArray, im: DoubleArray) {
  val n = re.size
  var j = 0
  for (i in 1 until n) {
   var bit = n shr 1
   while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
   j = j xor bit
   if (i < j) {
    val tr = re[i]; re[i] = re[j]; re[j] = tr
    val ti = im[i]; im[i] = im[j]; im[j] = ti
   }
  }
  var len = 2
  while (len <= n) {
   val angle = -2.0 * PI / len
   val wLenR = cos(angle); val wLenI = sin(angle)
   var i = 0
   while (i < n) {
    var wr = 1.0; var wi = 0.0
    for (k in 0 until len / 2) {
     val uR = re[i + k]; val uI = im[i + k]
     val vR = re[i + k + len / 2] * wr - im[i + k + len / 2] * wi
     val vI = re[i + k + len / 2] * wi + im[i + k + len / 2] * wr
     re[i + k] = uR + vR; im[i + k] = uI + vI
     re[i + k + len / 2] = uR - vR; im[i + k + len / 2] = uI - vI
     val nextWr = wr * wLenR - wi * wLenI
     wi = wr * wLenI + wi * wLenR; wr = nextWr
    }
    i += len
   }
   len = len shl 1
  }
 }

 private fun cosine(a: DoubleArray, b: DoubleArray): Double {
  var dot = 0.0; var aa = 0.0; var bb = 0.0
  for (i in a.indices) { dot += a[i] * b[i]; aa += a[i] * a[i]; bb += b[i] * b[i] }
  val denom = sqrt(aa) * sqrt(bb)
  return if (denom <= 1e-12) 0.0 else dot / denom
 }
 private fun loadVector(): DoubleArray? {
  val raw = prefs.getString("owner_mfcc", null) ?: return null
  val values = raw.split(",").mapNotNull { it.toDoubleOrNull() }
  return if (values.size == coeffs * 2) values.toDoubleArray() else null
 }
}
