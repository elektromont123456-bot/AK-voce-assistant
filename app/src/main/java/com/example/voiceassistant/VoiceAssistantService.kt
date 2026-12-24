package com.example.voiceassistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import java.util.Locale

class VoiceAssistantService:Service(){
 private val handler=Handler(Looper.getMainLooper())
 private var recognizer:SpeechRecognizer?=null
 private lateinit var verifier:SpeakerVerifier
 private lateinit var executor:CommandExecutor
 private var busy=false
 private var destroyed=false
 private val restart=Runnable{listen()}
 override fun onCreate(){
  super.onCreate()
  verifier=SpeakerVerifier(this);executor=CommandExecutor(this)
  val nm=getSystemService(NotificationManager::class.java)
  nm.createNotificationChannel(NotificationChannel("assistant_channel","Голосовой помощник",NotificationManager.IMPORTANCE_LOW))
  startForeground(1,notification("Постоянное прослушивание активно"))
  createRecognizer();listen()
 }
 private fun createRecognizer(){
  recognizer?.destroy()
  recognizer=SpeechRecognizer.createSpeechRecognizer(this).apply{
   setRecognitionListener(object:RecognitionListener{
    override fun onReadyForSpeech(params:Bundle?){}
    override fun onBeginningOfSpeech(){}
    override fun onRmsChanged(rmsdB:Float){}
    override fun onBufferReceived(buffer:ByteArray?){}
    override fun onEndOfSpeech(){}
    override fun onError(error:Int){if(!destroyed&&!busy)schedule(if(error==SpeechRecognizer.ERROR_RECOGNIZER_BUSY)900 else 450)}
    override fun onResults(results:Bundle?){if(!destroyed&&!busy)handle(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())}
    override fun onPartialResults(partialResults:Bundle?){}
    override fun onEvent(eventType:Int,params:Bundle?){}
   })
  }
 }
 private fun handle(raw:String){
  val phrase=normalize(raw)
  if(phrase.isBlank()){schedule(300);return}
  val blocked=readBlacklist()
  if((0 until blocked.length()).any{phrase==normalize(blocked.optString(it))}){schedule(350);return}
  val commands=readCommands()
  var match:org.json.JSONObject?=null
  for(i in 0 until commands.length()){
   val c=commands.optJSONObject(i)?:continue
   if(normalize(c.optString("phrase"))==phrase && c.optString("vector").isNotBlank()){match=c;break}
  }
  if(match==null){schedule(350);return}
  verifyAndExecute(match!!)
 }
 private fun verifyAndExecute(command:org.json.JSONObject){
  busy=true;handler.removeCallbacks(restart)
  try{recognizer?.cancel()}catch(_:Exception){}
  notifyState("Повтори команду «${command.optString("phrase")}» сейчас")
  Thread{
   // User repeats the exact registered phrase once; only this command's stored voice sample can authorize it.
   val candidate=verifier.recordAndExtractVector(4000)
   val reference=verifier.parseVector(command.optString("vector"))
   val score=if(candidate!=null&&reference!=null)verifier.similarity(candidate,reference) else 0.0
   val accepted=score>=0.82
   handler.post{
    if(!destroyed){
     if(accepted){
      val result=executor.executeProfileCommand(command)
      notifyState("Команда выполнена: "+command.optString("phrase"))
     }else notifyState("Команда не подтверждена. Ожидаю дальше.")
     busy=false;schedule(500)
    }
   }
  }.start()
 }
 private fun readCommands()=try{JSONArray(getSharedPreferences("voice_commands",MODE_PRIVATE).getString("commands","[]"))}catch(_:Exception){JSONArray()}
 private fun readBlacklist()=try{JSONArray(getSharedPreferences("voice_blacklist",MODE_PRIVATE).getString("items","[]"))}catch(_:Exception){JSONArray()}
 private fun listen(){
  if(destroyed||busy)return
  val i=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply{
   putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
   putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ru-RU")
   putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,false)
   putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,3)
  }
  try{recognizer?.startListening(i)}catch(_:Exception){createRecognizer();schedule(1000)}
 }
 private fun schedule(ms:Long){if(!destroyed&&!busy){handler.removeCallbacks(restart);handler.postDelayed(restart,ms)}}
 private fun normalize(s:String)=s.lowercase().replace('ё','е').replace(Regex("[^a-zа-я0-9\\s]")," ").replace(Regex("\\s+")," ").trim()
 private fun notification(s:String):Notification=NotificationCompat.Builder(this,"assistant_channel").setContentTitle("AK Voice Assistant").setContentText(s).setSmallIcon(android.R.drawable.ic_btn_speak_now).setOngoing(true).build()
 private fun notifyState(s:String){getSystemService(NotificationManager::class.java).notify(1,notification(s))}
 override fun onDestroy(){destroyed=true;handler.removeCallbacksAndMessages(null);recognizer?.destroy();super.onDestroy()}
 override fun onBind(intent:Intent?):IBinder?=null
}
