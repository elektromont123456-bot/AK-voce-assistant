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

    private fun normalizePhrase(input: String): String = input
    .lowercase()
    .replace('ё', 'е')
    .replace('э', 'е')
    .replace(Regex("[^a-zа-я0-9\\s]"), " ")
    .replace(Regex("\\s+"), " ")
    .trim()

private fun matchesWakePhrase(normalized: String): String? {
    val variants = listOf(
        "треш 26",
        "треш двадцать шесть",
        "треш два шесть",
        "треш 2 6",
        "треш26"
    )
    return variants.firstOrNull { normalized.contains(it) }
}
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private lateinit var verifier: SpeakerVerifier
    private lateinit var executor: CommandExecutor

    private var awaitingCommand = false
    private var isVerifyingVoice = false
    private var isDestroyed = false

    private val restartRunnable = Runnable { startListening() }
    private val timeoutRunnable = Runnable {
        awaitingCommand = false
        updateNotification("Ожидаю «треш 26»")
    }

    override fun onCreate() {
        super.onCreate()
        verifier = SpeakerVerifier(this)
        executor = CommandExecutor(this)
        tts = TextToSpeech(this, this)

        createNotificationChannel()
        startForeground(1, buildNotification("Ожидаю «треш 26»"))

        recreateRecognizer()
        startListening()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("ru", "RU")
        }
    }

    private fun recreateRecognizer() {
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    if (isDestroyed || isVerifyingVoice) return
                    if (error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        recreateRecognizer()
                    }
                    scheduleRestart(900)
                }

                override fun onResults(results: Bundle?) {
                    if (isDestroyed || isVerifyingVoice) return
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.lowercase()
                        ?.trim()
                        .orEmpty()
                    handleRecognizedText(text)
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun handleRecognizedText(text: String) {
        if (text.isEmpty()) {
            scheduleRestart(400)
            return
        }

        if (!awaitingCommand) {
            val wakeWord = wakePhrases.firstOrNull { text.contains(it) }
            if (wakeWord != null) {
                val commandPart = text.substringAfter(wakeWord).trim()
                if (commandPart.isNotEmpty()) {
                    verifyVoiceThenExecute(commandPart)
                } else {
                    awaitingCommand = true
                    updateNotification("Слушаю команду...")
                    speak("Слушаю")
                    mainHandler.removeCallbacks(timeoutRunnable)
                    mainHandler.postDelayed(timeoutRunnable, 6000)
                    scheduleRestart(700)
                }
            } else {
                scheduleRestart(400)
            }
        } else {
            mainHandler.removeCallbacks(timeoutRunnable)
            awaitingCommand = false
            updateNotification("Ожидаю «треш 26»")
            verifyVoiceThenExecute(text)
        }
    }

    private fun verifyVoiceThenExecute(command: String) {
        if (!verifier.hasVoiceprint()) {
            speak("Сначала запишите голос владельца")
            scheduleRestart(1500)
            return
        }

        // Останавливаем SpeechRecognizer на время AudioRecord, чтобы не было конфликта микрофона
        isVerifyingVoice = true
        mainHandler.removeCallbacks(restartRunnable)
        try {
            speechRecognizer?.cancel()
        } catch (_: Exception) {
        }
        updateNotification("Проверяю голос владельца...")
        speak("Повторите команду")

        Thread {
            val sample = verifier.recordAndExtractVector(2000)
            val isOwner = sample != null && verifier.verifyVoice(sample)
            mainHandler.post {
                isVerifyingVoice = false
                if (isOwner) {
                    val reply = executor.execute(command)
                    speak(reply)
                } else {
                    speak("Доступ запрещён")
                }
                updateNotification("Ожидаю «треш 26»")
                scheduleRestart(1500)
            }
        }.start()
    }

    private fun startListening() {
        if (isDestroyed || isVerifyingVoice) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        try {
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            recreateRecognizer()
            scheduleRestart(1200)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (isDestroyed || isVerifyingVoice) return
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "assistant_tts")
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            "assistant_channel",
            "Голосовой помощник",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, "assistant_channel")
            .setContentTitle("Треш 26")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(1, buildNotification(text))
    }

    override fun onDestroy() {
        isDestroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        speechRecognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
