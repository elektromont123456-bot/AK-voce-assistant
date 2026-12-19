package com.example.voiceassistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat

class CommandExecutor(private val context: Context) {

    fun execute(rawCommand: String): String {
        val cmd = rawCommand.lowercase().trim()

        return when {
            cmd.contains("включи фонарик") || cmd.contains("фонарик включи") -> toggleFlashlight(true)
            cmd.contains("выключи фонарик") || cmd.contains("фонарик выключи") -> toggleFlashlight(false)
            cmd.contains("громче") || cmd.contains("прибавь громкость") -> {
                adjustVolume(AudioManager.ADJUST_RAISE)
                "Громкость увеличена"
            }
            cmd.contains("тише") || cmd.contains("убавь громкость") -> {
                adjustVolume(AudioManager.ADJUST_LOWER)
                "Громкость уменьшена"
            }
            cmd.contains("без звука") || cmd.contains("выключи звук") -> {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
                "Звук выключен"
            }
            cmd.contains("камера") || cmd.contains("открой камеру") -> {
                startSafeIntent(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "Открываю камеру")
            }
            cmd.contains("настройки") -> {
                startSafeIntent(Intent(Settings.ACTION_SETTINGS), "Открываю настройки")
            }
            cmd.contains("вай фай") || cmd.contains("wi-fi") || cmd.contains("интернет") -> {
                val panelIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                } else {
                    Intent(Settings.ACTION_WIRELESS_SETTINGS)
                }
                startSafeIntent(panelIntent, "Открываю настройки сети")
            }
            cmd.contains("youtube") || cmd.contains("ютуб") -> openApp("com.google.android.youtube", "YouTube")
            cmd.contains("телеграм") || cmd.contains("telegram") -> openApp("org.telegram.messenger", "Telegram")
            cmd.contains("ватсап") || cmd.contains("whatsapp") -> openApp("com.whatsapp", "WhatsApp")
            cmd.contains("браузер") || cmd.contains("хром") -> {
                startSafeIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://google.com")), "Открываю браузер")
            }
            cmd.contains("позвони") -> {
                val digits = cmd.filter { it.isDigit() || it == '+' }
                if (digits.length >= 3) {
                    val hasCallPerm = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CALL_PHONE
                    ) == PackageManager.PERMISSION_GRANTED
                    val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
                    startSafeIntent(Intent(action, Uri.parse("tel:$digits")), "Звоню на $digits")
                } else {
                    startSafeIntent(Intent(Intent.ACTION_DIAL), "Открываю набор номера")
                }
            }
            else -> "Команда не распознана"
        }
    }

    private fun toggleFlashlight(enable: Boolean): String {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val flashCameraId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Вспышка не найдена"

            cm.setTorchMode(flashCameraId, enable)
            if (enable) "Фонарик включён" else "Фонарик выключен"
        } catch (_: Exception) {
            "Ошибка фонарика"
        }
    }

    private fun adjustVolume(direction: Int) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        repeat(2) {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        }
    }

    private fun openApp(packageName: String, name: String): String {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
        return if (intent != null) {
            startSafeIntent(intent, "Открываю $name")
        } else {
            "Приложение $name не установлено"
        }
    }

    private fun startSafeIntent(intent: Intent, okMessage: String): String {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            okMessage
        } catch (_: Exception) {
            "Не удалось открыть"
        }
    }
}
