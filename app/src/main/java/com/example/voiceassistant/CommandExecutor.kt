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
 fun execute(raw: String): String {
  val c = raw.lowercase().trim()
  return when {
   c.contains("включи фонарик") -> flashlight(true)
   c.contains("выключи фонарик") -> flashlight(false)
   c.contains("громче") || c.contains("прибавь громкость") -> { volume(AudioManager.ADJUST_RAISE); "Громкость увеличена" }
   c.contains("тише") || c.contains("убавь громкость") -> { volume(AudioManager.ADJUST_LOWER); "Громкость уменьшена" }
   c.contains("без звука") || c.contains("выключи звук") -> { (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).setStreamVolume(AudioManager.STREAM_MUSIC,0,AudioManager.FLAG_SHOW_UI); "Звук выключен" }
   c.contains("камера") -> open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),"Открываю камеру")
   c.contains("настройки") -> open(Intent(Settings.ACTION_SETTINGS),"Открываю настройки")
   c.contains("вай фай") || c.contains("wi-fi") || c.contains("интернет") -> open(if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else Intent(Settings.ACTION_WIRELESS_SETTINGS),"Открываю настройки сети")
   c.contains("ютуб") || c.contains("youtube") -> openApp("com.google.android.youtube","YouTube")
   c.contains("телеграм") || c.contains("telegram") -> openApp("org.telegram.messenger","Telegram")
   c.contains("ватсап") || c.contains("whatsapp") -> openApp("com.whatsapp","WhatsApp")
   c.contains("позвони") || c.contains("позвонить") -> {
    val digits = c.filter { it.isDigit() || it == '+' }
    if (digits.length >= 3) open(Intent(if (ContextCompat.checkSelfPermission(context,Manifest.permission.CALL_PHONE)==PackageManager.PERMISSION_GRANTED) Intent.ACTION_CALL else Intent.ACTION_DIAL,Uri.parse("tel:$digits")),"Открываю вызов")
    else open(Intent(Intent.ACTION_DIAL),"Открываю набор номера")
   }
   else -> { context.sendBroadcast(Intent(AppScannerService.ACTION_EXECUTE_COMMAND).setPackage(context.packageName).putExtra("phrase",c)); "Ищу сохранённую команду" }
  }
 }
 private fun flashlight(on: Boolean): String {
  return try {
   val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
   val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
       ?: return "Вспышка не найдена"
   cm.setTorchMode(id,on)
   if (on) "Фонарик включён" else "Фонарик выключен"
  } catch (_: Exception) { "Не удалось переключить фонарик" }
 }
 private fun volume(d: Int) { (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC,d,AudioManager.FLAG_SHOW_UI) }
 private fun openApp(pkg: String,name: String): String { val i=context.packageManager.getLaunchIntentForPackage(pkg) ?: return "Приложение не установлено"; return open(i,"Открываю $name") }
 private fun open(i: Intent,msg: String): String = try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); context.startActivity(i); msg } catch (_: Exception) { "Не удалось выполнить команду" }
}