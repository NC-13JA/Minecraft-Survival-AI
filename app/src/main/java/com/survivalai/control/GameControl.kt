package com.survivalai.control
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
object GameControl {
 const val ACTION_GESTURE="com.survivalai.action.GAME_GESTURE"
 const val ACTION_AGENT_CONTROL="com.survivalai.action.AGENT_CONTROL"
 const val ACTION_AGENT_STATUS="com.survivalai.action.AGENT_STATUS"
 const val EXTRA_ENABLED="enabled"; const val EXTRA_KIND="kind"
 const val EXTRA_X1="x1"; const val EXTRA_Y1="y1"; const val EXTRA_X2="x2"; const val EXTRA_Y2="y2"; const val EXTRA_DURATION="duration"
 fun isAccessibilityEnabled(context:Context):Boolean {
  val expected=ComponentName(context,GameAccessibilityService::class.java)
  val enabled=Settings.Secure.getString(context.contentResolver,Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?:return false
  val splitter=TextUtils.SimpleStringSplitter(':'); splitter.setString(enabled)
  return splitter.any { ComponentName.unflattenFromString(it)==expected }
 }
 fun setAutonomous(context:Context,enabled:Boolean) {
  context.getSharedPreferences("survival_agent",Context.MODE_PRIVATE).edit().putBoolean("enabled",enabled).apply()
  context.sendBroadcast(Intent(ACTION_AGENT_CONTROL).setPackage(context.packageName).putExtra(EXTRA_ENABLED,enabled))
 }
 fun testMoveForward(context:Context)=send(context,"swipe",0.13f,0.84f,0.13f,0.70f,650L)
 fun swipe(context:Context,x1:Float,y1:Float,x2:Float,y2:Float,duration:Long=350L)=send(context,"swipe",x1,y1,x2,y2,duration)
 private fun send(c:Context,k:String,x1:Float,y1:Float,x2:Float,y2:Float,d:Long) {
  c.sendBroadcast(Intent(ACTION_GESTURE).setPackage(c.packageName).apply {
   putExtra(EXTRA_KIND,k); putExtra(EXTRA_X1,x1.coerceIn(0f,1f)); putExtra(EXTRA_Y1,y1.coerceIn(0f,1f))
   putExtra(EXTRA_X2,x2.coerceIn(0f,1f)); putExtra(EXTRA_Y2,y2.coerceIn(0f,1f)); putExtra(EXTRA_DURATION,d.coerceIn(80L,3500L))
  })
 }
}
