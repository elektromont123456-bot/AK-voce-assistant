package com.example.voiceassistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var verifier: SpeakerVerifier
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        verifier = SpeakerVerifier(this)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }

        statusText = TextView(this).apply {
            textSize = 18f
            gravity = Gravity.CENTER
            text = if (verifier.hasVoiceprint()) {
                "Профиль голоса сохранён. Можно запускать."
            } else {
                "Запишите 2–3 образца голоса перед запуском."
            }
        }

        val enrollBtn = Button(this).apply {
            text = "1. Записать образец голоса"
            setOnClickListener {
                if (!hasMicPermission()) {
                    requestAllPermissions()
                    return@setOnClickListener
                }
                statusText.text = "Говорите ровно 2.5 сек..."
                verifier.enrollSample { ok, count ->
                    runOnUiThread {
                        statusText.text = if (ok) {
                            "Образец сохранён (всего: $count)"
                        } else {
                            "Ошибка записи микрофона"
                        }
                    }
                }
            }
        }

        val startBtn = Button(this).apply {
            text = "2. Запустить «Треш 26»"
            setOnClickListener {
                if (!hasMicPermission()) {
                    requestAllPermissions()
                    return@setOnClickListener
                }
                val intent = Intent(this@MainActivity, VoiceAssistantService::class.java)
                ContextCompat.startForegroundService(this@MainActivity, intent)
                statusText.text = "Сервис активен. Скажите «треш 26»"
            }
        }

        val stopBtn = Button(this).apply {
            text = "Остановить"
            setOnClickListener {
                stopService(Intent(this@MainActivity, VoiceAssistantService::class.java))
                statusText.text = "Сервис остановлен"
            }
        }

        layout.addView(statusText)
        layout.addView(enrollBtn)
        layout.addView(startBtn)
        layout.addView(stopBtn)
        setContentView(layout)

        requestAllPermissions()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100 && !hasMicPermission()) {
            statusText.text = "Без разрешения на микрофон работа невозможна."
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestAllPermissions() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA,
            Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        ActivityCompat.requestPermissions(this, perms.toTypedArray(), 100)
    }
}
