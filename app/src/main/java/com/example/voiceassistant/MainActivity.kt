package com.example.voiceassistant

import android.Manifest
import android.content.Intent
import android.app.ActivityManager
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
 private val commandPrefs by lazy { getSharedPreferences("voice_commands", MODE_PRIVATE) }
 private val blackPrefs by lazy { getSharedPreferences("voice_blacklist", MODE_PRIVATE) }
 private var restartAssistantAfterTraining = false

 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  val scroll = ScrollView(this)
  panel = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(18,18,18,30) }
  scroll.addView(panel)
  panel.addView(TextView(this).apply { text="AK VOICE ASSISTANT"; textSize=27f; gravity=Gravity.CENTER; setPadding(0,8,0,8) })
  panel.addView(TextView(this).apply { text="ГОЛОСОВОЕ УПРАВЛЕНИЕ"; textSize=15f; gravity=Gravity.CENTER })
  status=TextView(this).apply { textSize=16f; gravity=Gravity.CENTER; setPadding(4,16,4,16) }; panel.addView(status)
  section("1. ГОЛОСОВОЙ ПРОФИЛЬ ВЛАДЕЛЬЦА")
  button("Записать / обновить профиль (10 секунд)") { enrollOwner() }
  button("Удалить профиль владельца") {
   android.app.AlertDialog.Builder(this).setTitle("Удалить профиль?")
    .setMessage("Команды останутся, но запуск помощника будет заблокирован до новой записи.")
    .setPositiveButton("Удалить") { _,_-> SpeakerVerifier(this).deleteVoiceprint(); refreshStatus() }
    .setNegativeButton("Отмена",null).show()
  }
  section("2. МОИ ГОЛОСОВЫЕ КОМАНДЫ")
  button("＋ Записать новую команду") { addVoiceCommand() }
  button("Список команд — изменить / удалить") { showCommands() }
  section("3. ЧЁРНЫЙ СПИСОК")
  button("Добавить запрещённое слово или фразу") { addBlacklistEntry() }
  button("Просмотреть / удалить записи чёрного списка") { showBlacklist() }
  section("4. ПРИЛОЖЕНИЯ И ИХ КНОПКИ")
  button("Сканировать установленные приложения") { showApps() }
  button("Включить доступ к кнопкам (Спец. возможности)") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
  button("Показать кнопки текущего приложения") { showScanned() }
  section("5. УПРАВЛЕНИЕ ТЕЛЕФОНОМ")
  button("＋ Добавить команду громкости / медиа / телефона") { addBuiltInCommand() }
  section("6. ПОСТОЯННОЕ ПРОСЛУШИВАНИЕ")
  button("▶ Запустить помощника без звуковых сигналов") {
   if (!SpeakerVerifier(this).hasVoiceprint()) status.text="Сначала запиши голосовой профиль владельца."
   else ContextCompat.startForegroundService(this,Intent(this,VoiceAssistantService::class.java))
  }
  button("■ Остановить помощника") { stopService(Intent(this,VoiceAssistantService::class.java)) }
  button("Обновить состояние") { refreshStatus() }
  setContentView(scroll)
  val required= mutableListOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA,Manifest.permission.CALL_PHONE)
  if(Build.VERSION.SDK_INT>=33) required.add(Manifest.permission.POST_NOTIFICATIONS)
  val missing=required.filter { ContextCompat.checkSelfPermission(this,it)!=PackageManager.PERMISSION_GRANTED }
  if(missing.isNotEmpty()) ActivityCompat.requestPermissions(this,missing.toTypedArray(),100)
  refreshStatus()
 }
 override fun onResume(){ super.onResume(); if(::status.isInitialized) refreshStatus() }
 private fun section(s:String){ panel.addView(TextView(this).apply { text=s; textSize=17f; setPadding(2,18,2,5) }) }
 private fun button(s:String,action:()->Unit){ panel.addView(Button(this).apply { text=s; isAllCaps=false; setOnClickListener { action() } }) }
 private fun refreshStatus(){
  val owner=if(SpeakerVerifier(this).hasVoiceprint()) "Профиль владельца: записан" else "Профиль владельца: НЕ ЗАПИСАН"
  val a=try{JSONArray(commandPrefs.getString("commands","[]")).length()}catch(_:Exception){0}
  val b=try{JSONArray(blackPrefs.getString("items","[]")).length()}catch(_:Exception){0}
  val enabled=Settings.Secure.getString(contentResolver,Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
  status.text="$owner\nЗаписанных команд: $a | Чёрный список: $b\nСлужба кнопок: "+if(enabled.contains(AppScannerService::class.java.name)) "включена" else "выключена"
 }
 private fun enrollOwner(){
  if(ContextCompat.checkSelfPermission(this,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){ActivityCompat.requestPermissions(this,arrayOf(Manifest.permission.RECORD_AUDIO),100);return}
  pauseAssistantForTraining()
  val counter=TextView(this).apply{textSize=22f;gravity=Gravity.CENTER;text="Повторяй «треш 26»\n10 сек."}
  val d=android.app.AlertDialog.Builder(this).setTitle("Запись голоса владельца").setView(counter).setCancelable(false).create()
  d.show()
  Thread{
   Thread.sleep(350) // Дать Android полностью освободить микрофон после остановки распознавания.\n    val v=SpeakerVerifier(this).recordAndExtractVector(10000){left->runOnUiThread{if(d.isShowing)counter.text="Повторяй «треш 26»\nОсталось: $left сек."}}
   runOnUiThread{
    if(d.isShowing)d.dismiss()
    if(v==null){toast("Запись не получилась. Повтори в тихом месте.");resumeAssistantAfterTraining()}
    else android.app.AlertDialog.Builder(this).setTitle("Сохранить профиль?")
     .setMessage("Сохранить новый голосовой профиль владельца?")
     .setPositiveButton("Сохранить"){_,_->SpeakerVerifier(this).saveVoiceprint(v);refreshStatus();resumeAssistantAfterTraining()}
     .setNegativeButton("Отмена"){_,_->resumeAssistantAfterTraining()}
     .setOnCancelListener{resumeAssistantAfterTraining()}.show()
   }
  }.start()
 }
 private fun addVoiceCommand(){
  if(ContextCompat.checkSelfPermission(this,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){ActivityCompat.requestPermissions(this,arrayOf(Manifest.permission.RECORD_AUDIO),100);return}
  val phrase=EditText(this).apply{hint="Точная команда, например: Ютуб";setSingleLine(true)}
  val actions=arrayOf("Открыть приложение","YouTube: поиск музыки/видео","Google: поиск","Громкость громче","Громкость тише","Без звука","Воспроизведение / пауза","Следующее видео / трек","Остановить видео / музыку","Телефон: открыть набор")
  val spinner=Spinner(this).apply{adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,actions)}
  val apps=installedApps()
  val appSpinner=Spinner(this).apply{adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,apps.map{"${it.first}|${it.second}"})}
  val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;addView(phrase);addView(TextView(this@MainActivity).apply{text="Действие"});addView(spinner);addView(TextView(this@MainActivity).apply{text="Приложение (для действия «Открыть приложение»)"});addView(appSpinner)}
  android.app.AlertDialog.Builder(this).setTitle("Новая голосовая команда").setMessage("Сначала произнеси команду в микрофон. Запись станет индивидуальным образцом этой команды.")
   .setView(box).setPositiveButton("Записать образец"){_,_->
    val p=normalize(phrase.text.toString()); if(p.isBlank()){toast("Введи фразу команды");return@setPositiveButton}
    val action=actions[spinner.selectedItemPosition]
    val selected=apps.getOrNull(appSpinner.selectedItemPosition)
    recordCommand(p,action,selected?.second.orEmpty())
   }.setNegativeButton("Отмена",null).show()
 }
 private fun recordCommand(phrase:String,action:String,pkg:String,target:JSONObject?=null){
  // Pause SpeechRecognizer before AudioRecord enrollment to release microphone.
  pauseAssistantForTraining()
  val counter=TextView(this).apply{textSize=21f;gravity=Gravity.CENTER;text="Произнеси только «$phrase»\nЗапись до 4 секунд"}
  val d=android.app.AlertDialog.Builder(this).setTitle("Запись образца команды").setView(counter).setCancelable(false).create()
  d.show()
  Thread{
   Thread.sleep(350) // Дать Android полностью освободить микрофон после остановки распознавания.\n    val v=SpeakerVerifier(this).recordAndExtractVector(4000){left->runOnUiThread{if(d.isShowing)counter.text="Произнеси «$phrase»\nОсталось: $left сек."}}
   runOnUiThread{
    if(d.isShowing)d.dismiss()
    if(v==null){toast("Не удалось записать образец. Проверь микрофон и повтори.");resumeAssistantAfterTraining()}
    else{
     val all=readCommands()
     val item=JSONObject().apply{
      put("phrase",phrase);put("action",action);put("packageName",pkg);put("vector",v.joinToString(","))
      if(target!=null){put("viewId",target.optString("viewId"));put("text",target.optString("text"));put("description",target.optString("description"));put("className",target.optString("className"))}
     }
     var replaced=false
     for(i in 0 until all.length()){
      val old=all.optJSONObject(i)
      if(old?.optString("phrase")==phrase){all.put(i,item);replaced=true;break}
     }
     if(!replaced)all.put(item)
     commandPrefs.edit().putString("commands",all.toString()).apply()
     refreshStatus()
     toast("Команда «$phrase» сохранена. Всего команд: ${all.length()}")
     resumeAssistantAfterTraining()
    }
   }
  }.start()
 }
 private fun addBuiltInCommand(){ addVoiceCommand() }
 private fun showCommands(){
  val a=readCommands();val labels=(0 until a.length()).map{a.optJSONObject(it)?.let{"${it.optString("phrase")} → ${it.optString("action")}"}?:""}
  if(labels.isEmpty()){toast("Команд пока нет");return}
  android.app.AlertDialog.Builder(this).setTitle("Мои голосовые команды").setItems(labels.toTypedArray()){_,which->
   val item=a.optJSONObject(which)?:return@setItems
   android.app.AlertDialog.Builder(this).setTitle(item.optString("phrase")).setItems(arrayOf("Перезаписать образец","Удалить команду")){_,choice->
    if(choice==0)recordCommand(item.optString("phrase"),item.optString("action"),item.optString("packageName"),item)
    else{a.remove(which);commandPrefs.edit().putString("commands",a.toString()).apply();refreshStatus()}
   }.show()
  }.show()
 }
 private fun addBlacklistEntry(){
  val e=EditText(this).apply{hint="Например: привет"}
  android.app.AlertDialog.Builder(this).setTitle("Запретить фразу").setMessage("Такая фраза никогда не будет запускать команду.").setView(e)
   .setPositiveButton("Добавить"){_,_->val p=normalize(e.text.toString());if(p.isNotBlank()){val a=readBlacklist();if(!contains(a,p))a.put(p);blackPrefs.edit().putString("items",a.toString()).apply();refreshStatus()}}
   .setNegativeButton("Отмена",null).show()
 }
 private fun showBlacklist(){
  val a=readBlacklist();if(a.length()==0){toast("Чёрный список пуст");return}
  android.app.AlertDialog.Builder(this).setTitle("Запрещённые фразы").setItems(Array(a.length()){a.optString(it)}){_,i->a.remove(i);blackPrefs.edit().putString("items",a.toString()).apply();refreshStatus()}.show()
 }
 private fun showApps(){
  val apps=installedApps()
  val labels=apps.map{it.first}.toTypedArray()
  android.app.AlertDialog.Builder(this).setTitle("Установленные приложения (${apps.size})").setItems(labels){_,i->
   val pkg=apps[i].second
   val options=arrayOf("Открыть приложение","Показать кнопки на экране")
   android.app.AlertDialog.Builder(this).setTitle(apps[i].first).setItems(options){_,choice->
    if(choice==0)packageManager.getLaunchIntentForPackage(pkg)?.let{startActivity(it)}
    else toast("Открой приложение, затем вернись и нажми «Показать кнопки текущего приложения».")
   }.show()
  }.show()
 }
 private fun installedApps():List<Pair<String,String>>{
  val pm=packageManager
  return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
   .distinctBy{it.activityInfo.packageName}.map{it.loadLabel(pm).toString() to it.activityInfo.packageName}.sortedBy{it.first.lowercase()}
 }
 private fun showScanned(){
  val a=try{JSONArray(getSharedPreferences("screen_scan",MODE_PRIVATE).getString("nodes","[]"))}catch(_:Exception){JSONArray()}
  if(a.length()==0){toast("Кнопки не найдены. Включи службу и открой приложение.");return}
  val labels=Array(a.length()){i->val n=a.optJSONObject(i);"\${i+1}. \${n?.optString("label")} "}
  android.app.AlertDialog.Builder(this).setTitle("Кнопки текущего экрана").setItems(labels){_,i->
   val n=a.optJSONObject(i)?:return@setItems
   val phrase=EditText(this).apply{hint="Команда для нажатия этой кнопки"}
   android.app.AlertDialog.Builder(this).setTitle("Назначить голосовую команду").setMessage(n.optString("label")).setView(phrase)
    .setPositiveButton("Записать образец"){_,_->val p=normalize(phrase.text.toString());if(p.isNotBlank()){
     recordCommand(p,"Нажать кнопку",n.optString("packageName"),n)
    }}.setNegativeButton("Отмена",null).show()
  }.show()
 }
 private fun pauseAssistantForTraining(){
  restartAssistantAfterTraining=isServiceRunning(VoiceAssistantService::class.java)
  if(restartAssistantAfterTraining) stopService(Intent(this,VoiceAssistantService::class.java))
 }
 private fun resumeAssistantAfterTraining(){
  if(restartAssistantAfterTraining){
   restartAssistantAfterTraining=false
   if(SpeakerVerifier(this).hasVoiceprint()) ContextCompat.startForegroundService(this,Intent(this,VoiceAssistantService::class.java))
  }
 }
 @Suppress("DEPRECATION")
 private fun isServiceRunning(serviceClass:Class<*>):Boolean{
  val manager=getSystemService(ACTIVITY_SERVICE) as ActivityManager
  return manager.getRunningServices(Int.MAX_VALUE).any{it.service.className==serviceClass.name}
 }
 private fun readCommands()=try{JSONArray(commandPrefs.getString("commands","[]"))}catch(_:Exception){JSONArray()}
 private fun readBlacklist()=try{JSONArray(blackPrefs.getString("items","[]"))}catch(_:Exception){JSONArray()}
 private fun contains(a:JSONArray,s:String)= (0 until a.length()).any{a.optString(it)==s}
 private fun normalize(s:String)=s.lowercase().replace('ё','е').replace(Regex("[^a-zа-я0-9 ]")," ").replace(Regex("\\s+")," ").trim()
 private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
}
