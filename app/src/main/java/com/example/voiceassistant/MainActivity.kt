package com.example.voiceassistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
 private lateinit var panel: LinearLayout
 private lateinit var status: TextView
 private val prefs by lazy { getSharedPreferences("voice_profile", MODE_PRIVATE) }

 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  val scroll = ScrollView(this)
  panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22,22,22,30) }
  scroll.addView(panel)
  panel.addView(TextView(this).apply { text = "AK VOICE ASSISTANT"; textSize = 25f; gravity = Gravity.CENTER })
  status = TextView(this).apply { textSize = 16f; gravity = Gravity.CENTER; setPadding(0,14,0,14) }
  panel.addView(status)
  button("Записать голос владельца (10 секунд)") { enroll() }
  button("Включить сканирование кнопок") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
  button("Показать найденные кнопки текущего экрана") { showScanned() }
  button("Показать установленные приложения") { showApps() }
  button("Запустить голосовое управление") {
   if (!prefs.contains("owner_vector")) status.text = "Сначала запиши голос владельца."
   else ContextCompat.startForegroundService(this, Intent(this, VoiceAssistantService::class.java))
  }
  button("Остановить голосовое управление") { stopService(Intent(this, VoiceAssistantService::class.java)) }
  button("Показать сохранённые команды") { showCommands() }
  setContentView(scroll)
  val required = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.CALL_PHONE)
  if (Build.VERSION.SDK_INT >= 33) required.add(Manifest.permission.POST_NOTIFICATIONS)
  val missing = required.filter { ContextCompat.checkSelfPermission(this,it) != PackageManager.PERMISSION_GRANTED }
  if (missing.isNotEmpty()) ActivityCompat.requestPermissions(this, missing.toTypedArray(), 100)
  refreshStatus()
 }
 override fun onResume() { super.onResume(); if (::status.isInitialized) refreshStatus() }

 private fun button(label: String, action: () -> Unit) {
  panel.addView(Button(this).apply { text = label; setOnClickListener { action() } })
 }
 private fun refreshStatus() {
  val voice = if (prefs.contains("owner_vector")) "Профиль голоса сохранён" else "Профиль голоса не записан"
  val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
  val scanner = if (enabled.contains(AppScannerService::class.java.name)) "Сканер включён" else "Сканер выключен"
  status.text = "$voice\n$scanner"
 }
 private fun enroll() {
  if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
   ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 100); return
  }
  val counter = TextView(this).apply { textSize = 24f; gravity = Gravity.CENTER; text = "Говори обычным голосом" }
  val dialog = android.app.AlertDialog.Builder(this).setTitle("Запись профиля").setView(counter).setNegativeButton("Отмена",null).create()
  dialog.show()
  Thread {
   for (s in 10 downTo 1) { runOnUiThread { counter.text = "Говори обычным голосом\nОсталось: $s сек." }; Thread.sleep(1000) }
   SpeakerVerifier(this).enrollSample(10000) { ok, count ->
    runOnUiThread { if (dialog.isShowing) dialog.dismiss(); status.text = if (ok) "Голосовой профиль сохранён. Образцов: $count" else "Запись не удалась. Проверь микрофон." }
   }
  }.start()
 }
 private fun showApps() {
  val pm = packageManager
  val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0).distinctBy { it.activityInfo.packageName }.sortedBy { it.loadLabel(pm).toString() }
  panel.addView(TextView(this).apply { text = "Установлено приложений: ${apps.size}"; textSize = 17f })
  apps.forEach { a ->
   panel.addView(Button(this).apply {
    text = a.loadLabel(pm).toString()
    setOnClickListener { pm.getLaunchIntentForPackage(a.activityInfo.packageName)?.let { startActivity(it) }; status.text = "Открыл приложение. Вернись сюда и загрузи найденные кнопки." }
   })
  }
 }
 private fun showScanned() {
  val nodes = try { JSONArray(getSharedPreferences("screen_scan",MODE_PRIVATE).getString("nodes","[]")) } catch (_: Exception) { JSONArray() }
  panel.addView(TextView(this).apply { text = "Найдено доступных элементов: ${nodes.length()}"; textSize = 18f })
  for (i in 0 until nodes.length()) {
   val n = nodes.optJSONObject(i) ?: continue
   panel.addView(Button(this).apply {
    text = "${i+1}. ${n.optString("label")}"
    setOnClickListener { assignCommand(n) }
   })
  }
  if (nodes.length() == 0) status.text = "Ничего не найдено. Включи службу, открой нужный экран приложения, затем вернись сюда."
 }
 private fun assignCommand(n: JSONObject) {
  val input = EditText(this).apply { hint = "Например: нажми поиск"; setSingleLine(true) }
  android.app.AlertDialog.Builder(this).setTitle("Назначить голосовую команду")
   .setMessage("Элемент: ${n.optString("label")}\nПриложение: ${n.optString("packageName")}")
   .setView(input).setPositiveButton("Сохранить") { _,_ ->
    val phrase = normalize(input.text.toString())
    if (phrase.isNotBlank()) {
     val all = readCommands()
     all.put(JSONObject().apply {
      put("phrase",phrase); put("packageName",n.optString("packageName")); put("viewId",n.optString("viewId"))
      put("text",n.optString("text")); put("description",n.optString("description"))
     })
     getSharedPreferences("voice_commands",MODE_PRIVATE).edit().putString("commands",all.toString()).apply()
     status.text = "Команда сохранена: $phrase"
    }
   }.setNegativeButton("Отмена",null).show()
 }
 private fun showCommands() {
  val all = readCommands()
  panel.addView(TextView(this).apply { text = "Сохранено команд: ${all.length()}" })
  for (i in 0 until all.length()) {
   val c = all.optJSONObject(i) ?: continue
   panel.addView(TextView(this).apply { text = "${c.optString("phrase")} → ${c.optString("packageName")}"; textSize = 15f })
  }
 }
 private fun readCommands() = try { JSONArray(getSharedPreferences("voice_commands",MODE_PRIVATE).getString("commands","[]")) } catch (_: Exception) { JSONArray() }
 private fun normalize(s: String) = s.lowercase().replace('ё','е').replace(Regex("[^a-zа-я0-9 ]")," ").replace(Regex("\\s+")," ").trim()
}