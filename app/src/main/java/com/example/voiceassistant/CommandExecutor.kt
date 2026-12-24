package com.example.voiceassistant

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.view.KeyEvent
import org.json.JSONObject

class CommandExecutor(private val context:Context){
 fun executeProfileCommand(c:JSONObject):String{
  val action=c.optString("action")
  val phrase=c.optString("phrase")
  val pkg=c.optString("packageName")
  return when(action){
   "Открыть приложение"->openApp(pkg)
   "YouTube: поиск музыки/видео"->open(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.youtube.com/results?search_query="+Uri.encode(phrase))))
   "Google: поиск"->open(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.google.com/search?q="+Uri.encode(phrase))))
   "Громкость громче"->{audio().adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_RAISE,0);"Громкость увеличена"}
   "Громкость тише"->{audio().adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_LOWER,0);"Громкость уменьшена"}
   "Без звука"->{audio().setStreamVolume(AudioManager.STREAM_MUSIC,0,0);"Звук выключен"}
   "Воспроизведение / пауза"->{media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);"Команда воспроизведения отправлена"}
   "Следующее видео / трек"->{media(KeyEvent.KEYCODE_MEDIA_NEXT);"Следующий трек"}
   "Остановить видео / музыку"->{media(KeyEvent.KEYCODE_MEDIA_STOP);"Остановка отправлена"}
   "Телефон: открыть набор"->open(Intent(Intent.ACTION_DIAL,Uri.parse("tel:")))
   "Нажать кнопку"->{context.sendBroadcast(Intent(AppScannerService.ACTION_EXECUTE_COMMAND).setPackage(context.packageName).putExtra("phrase",phrase));"Команда кнопки отправлена"}
   else->openApp(pkg)
  }
 }
 fun execute(raw:String):String{
  val c=raw.lowercase().trim()
  return when{
   c.contains("громче")||c.contains("прибавь громкость")->{audio().adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_RAISE,0);"Громкость увеличена"}
   c.contains("тише")||c.contains("убавь громкость")->{audio().adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_LOWER,0);"Громкость уменьшена"}
   c.contains("без звука")->{audio().setStreamVolume(AudioManager.STREAM_MUSIC,0,0);"Звук выключен"}
   c.contains("ютуб")||c.contains("youtube")->openApp("com.google.android.youtube")
   c.contains("тикток")||c.contains("tiktok")->openApp("com.zhiliaoapp.musically")
   c.contains("вайбер")||c.contains("viber")->openApp("com.viber.voip")
   c.contains("гугл")||c.contains("поиск")->open(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.google.com/search?q="+Uri.encode(c))))
   else->"Команда не зарегистрирована"
  }
 }
 private fun audio()=context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
 private fun media(code:Int){try{audio().dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code));audio().dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP,code))}catch(_:Exception){}}
 private fun openApp(pkg:String):String{
  if(pkg.isBlank())return "Не выбрано приложение"
  val i=context.packageManager.getLaunchIntentForPackage(pkg)?:return "Приложение не установлено"
  return open(i)
 }
 private fun open(i:Intent):String=try{i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);context.startActivity(i);"Выполнено"}catch(_:Exception){"Не удалось выполнить"}
}
