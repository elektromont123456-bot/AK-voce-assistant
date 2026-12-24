package com.example.voiceassistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import java.util.Locale

class VoiceAssistantService : Service(), TextToSpeech.OnInitListener {
 private val wakePhrases = listOf("треш 26","треш двадцать шесть","треш два шесть","треш 2 6","треш26")
 private val handler = Handler(Looper.getMainLooper())
 private var recognizer: SpeechRecognizer? = null
 private var tts: TextToSpeech? = null
 private lateinit var verifier: SpeakerVerifier
 private lateinit var executor: CommandExecutor
 private var awaiting = false
 private var verifying = false
 private var destroyed = false
 private val restart = Runnable { listen() }
 private val timeout = Runnable { awaiting = false; notifyState("Ожидаю «треш 26»") }

 override fun onCreate() {
  super.onCreate()
  verifier = SpeakerVerifier(this); executor = CommandExecutor(this); tts = TextToSpeech(this,this)
  getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("assistant_channel","Голосовой помощник",NotificationManager.IMPORTANCE_LOW))
  startForeground(1, notification("Ожидаю «треш 26»"))
  createRecognizer(); listen()
 }
 override fun onInit(status: Int) { if (status == TextToSpeech.SUCCESS) tts?.language = Locale("ru","RU") }
 private fun createRecognizer() {
  recognizer?.destroy()
  recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
   setRecognitionListener(object: RecognitionListener {
    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onError(error: Int) { if (!destroyed && !verifying) { if (error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) createRecognizer(); schedule(900) } }
    override fun onResults(results: Bundle?) { if (!destroyed && !verifying) handle(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()) }
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}
   })
  }
 }
 private fun handle(raw: String) {
  val text = normalize(raw)
  if (text.isBlank()) { schedule(400); return }
  if (!awaiting) {
   val wake = wakePhrases.firstOrNull { text.contains(normalize(it)) }
   if (wake == null) { schedule(400); return }
   val cmd = text.substringAfter(normalize(wake),"").trim()
   if (cmd.isNotBlank()) verifyThenRun(cmd) else {
    awaiting = true; say("Слушаю"); notifyState("Слушаю команду...")
    handler.removeCallbacks(timeout); handler.postDelayed(timeout,7000); schedule(500)
   }
  } else {
   awaiting = false; handler.removeCallbacks(timeout); verifyThenRun(text)
  }
 }
 private fun verifyThenRun(command: String) {
  if (!verifier.hasVoiceprint()) { say("Сначала запишите голос владельца"); schedule(1500); return }
  verifying = true
  awaiting = false
  handler.removeCallbacks(restart)
  handler.removeCallbacks(timeout)
  try { recognizer?.cancel() } catch (_: Exception) {}
  notifyState("Проверка голоса владельца")
  say("Для подтверждения повтори фразу треш двадцать шесть")
  // Give text-to-speech time to finish before opening the microphone.
  handler.postDelayed({
   Thread {
    val sample = verifier.recordAndExtractVector(3600)
    val owner = sample != null && verifier.verifyVoice(sample)
    handler.post {
     verifying = false
     if (owner) {
      notifyState("Голос подтверждён")
      say(executor.execute(command))
     } else {
      notifyState("Доступ запрещён: голос не совпал")
      say("Доступ запрещён. Голос не совпал")
     }
     handler.postDelayed({ notifyState("Ожидаю «треш 26»"); schedule(900) }, 900)
    }
   }.start()
  }, 1400)
 }
 private fun listen() {
  if (destroyed || verifying) return
  val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
   putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
   putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ru-RU")
   putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,false)
  }
  try { recognizer?.startListening(i) } catch (_: Exception) { createRecognizer(); schedule(1200) }
 }
 private fun schedule(ms: Long) { if (!destroyed && !verifying) { handler.removeCallbacks(restart); handler.postDelayed(restart,ms) } }
 private fun normalize(s: String) = s.lowercase().replace('ё','е').replace(Regex("[^a-zа-я0-9\\s]")," ").replace(Regex("\\s+")," ").trim()
 private fun say(s: String) { tts?.speak(s,TextToSpeech.QUEUE_FLUSH,null,"assistant") }
 private fun notification(s: String): Notification = NotificationCompat.Builder(this,"assistant_channel").setContentTitle("AK Voice Assistant").setContentText(s).setSmallIcon(android.R.drawable.ic_btn_speak_now).setOngoing(true).build()
 private fun notifyState(s: String) { getSystemService(NotificationManager::class.java).notify(1,notification(s)) }
 override fun onDestroy() { destroyed=true; handler.removeCallbacksAndMessages(null); recognizer?.destroy(); tts?.shutdown(); super.onDestroy() }
 override fun onBind(intent: Intent?): IBinder? = null
}
