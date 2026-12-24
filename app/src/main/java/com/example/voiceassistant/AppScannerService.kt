package com.example.voiceassistant

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

class AppScannerService : AccessibilityService() {
 private val receiver = object : BroadcastReceiver() {
  override fun onReceive(context: Context?, intent: Intent?) {
   if (intent?.action == ACTION_EXECUTE_COMMAND) executeCommand(normalize(intent.getStringExtra("phrase").orEmpty()))
  }
 }
 private var lastScan = 0L

 override fun onServiceConnected() {
  super.onServiceConnected()
  ContextCompat.registerReceiver(this, receiver, IntentFilter(ACTION_EXECUTE_COMMAND), ContextCompat.RECEIVER_NOT_EXPORTED)
  scan()
 }
 override fun onAccessibilityEvent(event: AccessibilityEvent?) {
  if (event == null) return
  if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
   if (System.currentTimeMillis() - lastScan > 500) scan()
  }
 }
 override fun onInterrupt() {}
 override fun onDestroy() {
  try { unregisterReceiver(receiver) } catch (_: Exception) {}
  super.onDestroy()
 }

 private fun scan() {
  val active = rootInActiveWindow ?: return
  val pkg = active.packageName?.toString().orEmpty()
  // Не перезаписываем результат собственным экраном помощника: после возврата
  // из целевого приложения его последняя карта кнопок должна остаться доступной.
  if (pkg == packageName) { active.recycle(); return }
  val items = JSONArray()
  collect(active, pkg, items, 0)
  getSharedPreferences("screen_scan", MODE_PRIVATE).edit()
   .putString("nodes", items.toString()).putString("package", pkg).apply()
  lastScan = System.currentTimeMillis()
  active.recycle()
 }

 private fun collect(n: AccessibilityNodeInfo, pkg: String, out: JSONArray, depth: Int) {
  if (depth > 25 || out.length() > 300) return
  if (n.isClickable || n.isLongClickable || n.isCheckable) {
   val text = n.text?.toString().orEmpty()
   val desc = n.contentDescription?.toString().orEmpty()
   val rect = android.graphics.Rect()
   n.getBoundsInScreen(rect)
   out.put(JSONObject().apply {
    put("packageName", pkg); put("text", text); put("description", desc)
    put("label", if (text.isNotBlank()) text else if (desc.isNotBlank()) desc else n.className?.toString().orEmpty())
    put("viewId", n.viewIdResourceName.orEmpty()); put("className", n.className?.toString().orEmpty())
    put("bounds", "${rect.left},${rect.top},${rect.right},${rect.bottom}")
   })
  }
  for (i in 0 until n.childCount) {
   val child = n.getChild(i) ?: continue
   collect(child, pkg, out, depth + 1)
   child.recycle()
  }
 }

 private fun executeCommand(phrase: String) {
  val saved = try { JSONArray(getSharedPreferences("voice_commands", MODE_PRIVATE).getString("commands", "[]")) } catch (_: Exception) { JSONArray() }
  for (i in 0 until saved.length()) {
   val c = saved.optJSONObject(i) ?: continue
   if (normalize(c.optString("phrase")) != phrase) continue
   val active = rootInActiveWindow ?: return
   if (active.packageName?.toString() != c.optString("packageName")) { active.recycle(); return }
   val target = findNode(active, c)
   target?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
   target?.recycle()
   active.recycle()
   return
  }
 }

 private fun findNode(n: AccessibilityNodeInfo, c: JSONObject): AccessibilityNodeInfo? {
  val id = c.optString("viewId")
  val txt = c.optString("text")
  val desc = c.optString("description")
  val matches = (id.isNotBlank() && n.viewIdResourceName == id) ||
   (txt.isNotBlank() && n.text?.toString() == txt) ||
   (desc.isNotBlank() && n.contentDescription?.toString() == desc)
  if (matches && (n.isClickable || n.isLongClickable || n.isCheckable)) return AccessibilityNodeInfo.obtain(n)
  for (i in 0 until n.childCount) {
   val child = n.getChild(i) ?: continue
   val found = findNode(child, c)
   child.recycle()
   if (found != null) return found
  }
  return null
 }

 private fun normalize(s: String) = s.lowercase().replace('ё','е')
  .replace(Regex("[^a-zа-я0-9 ]")," ").replace(Regex("\\s+")," ").trim()

 companion object { const val ACTION_EXECUTE_COMMAND = "com.example.voiceassistant.EXECUTE_COMMAND" }
}