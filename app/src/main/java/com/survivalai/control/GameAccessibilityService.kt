package com.survivalai.control
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.survivalai.ai.GroqClient
import com.survivalai.security.ApiKeyStore
import kotlinx.coroutines.*
import java.io.File

class GameAccessibilityService:AccessibilityService() {
 private var receiverRegistered=false
 @Volatile private var autonomousEnabled=false
 private var lastDecisionAt=0L
 private var decisionJob:Job?=null
 private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
 private val receiver=object:BroadcastReceiver(){
  override fun onReceive(c:Context?,i:Intent?){ when(i?.action){
   GameControl.ACTION_GESTURE->gesture(i.getStringExtra(GameControl.EXTRA_KIND)?:return,i.getFloatExtra(GameControl.EXTRA_X1,.5f),i.getFloatExtra(GameControl.EXTRA_Y1,.5f),i.getFloatExtra(GameControl.EXTRA_X2,.5f),i.getFloatExtra(GameControl.EXTRA_Y2,.5f),i.getLongExtra(GameControl.EXTRA_DURATION,300L))
   GameControl.ACTION_AGENT_CONTROL->{ autonomousEnabled=i.getBooleanExtra(GameControl.EXTRA_ENABLED,false); if(autonomousEnabled){lastDecisionAt=0L;status("الوكيل نشط؛ ينتظر صورة اللعبة.")}else{decisionJob?.cancel();status("أُوقف اللاعب المستقل.")} }
   com.survivalai.capture.ScreenCaptureService.ACTION_FRAME_UPDATED->{if(autonomousEnabled)i.getStringExtra(com.survivalai.capture.ScreenCaptureService.EXTRA_FRAME_PATH)?.let { think(File(it)) } }
  }}
 }
 override fun onServiceConnected(){
  super.onServiceConnected()
  val f=IntentFilter().apply{addAction(GameControl.ACTION_GESTURE);addAction(GameControl.ACTION_AGENT_CONTROL);addAction(com.survivalai.capture.ScreenCaptureService.ACTION_FRAME_UPDATED)}
  if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,f,Context.RECEIVER_NOT_EXPORTED) else @Suppress("DEPRECATION") registerReceiver(receiver,f)
  receiverRegistered=true
  autonomousEnabled=getSharedPreferences("survival_agent",MODE_PRIVATE).getBoolean("enabled",false)
  status("خدمة التحكم متصلة وجاهزة.")
 }
 private fun think(frame:File){
  val now=SystemClock.elapsedRealtime()
  if(now-lastDecisionAt<2200L||decisionJob?.isActive==true||!frame.exists()||frame.length()==0L)return
  lastDecisionAt=now
  val key=ApiKeyStore.read(this)
  if(key.isNullOrBlank()){autonomousEnabled=false;getSharedPreferences("survival_agent",MODE_PRIVATE).edit().putBoolean("enabled",false).apply();status("مفتاح Groq غير محفوظ؛ أوقف الوكيل.");return}
  val copy=File(cacheDir,"agent_frame_${now}.jpg")
  runCatching{frame.copyTo(copy,true)}.onFailure{status("تعذر نسخ إطار اللعبة: ${it.message}");return}
  val w=getSharedPreferences("survival_world",MODE_PRIVATE)
  val ctx="Minecraft Bedrock Android. Seed=${w.getString("seed","غير معروف")}; goal=${w.getString("goal","Survival")}; coordinates X=${w.getString("x","?")},Y=${w.getString("y","?")},Z=${w.getString("z","?")}."
  val p=getSharedPreferences("survival_agent",MODE_PRIVATE)
  val memory=p.getString("recent_memory","لا توجد أفعال سابقة.")?:"لا توجد أفعال سابقة."
  val stage0=p.getString("stage","SURVIVAL")?:"SURVIVAL"
  val objective0=p.getString("objective","تأمين الموارد الأساسية")?:"تأمين الموارد الأساسية"
  decisionJob=scope.launch{
   try{
    status("يرسل صورة Minecraft إلى Groq لتحليلها…")
    val d=GroqClient.decideAction(key,copy,"$ctx المرحلة: $stage0. الهدف السابق: $objective0",memory).getOrElse{status("خطأ Groq: ${it.message?: "اتصال غير ناجح"}");return@launch}
    val a=d.optString("action","WAIT").uppercase()
    val duration=d.optLong("duration_ms",400L).coerceIn(180L,850L)
    val confidence=d.optDouble("confidence",0.0).coerceIn(0.0,1.0)
    val allowed=setOf("WAIT","MOVE_FORWARD","MOVE_BACKWARD","MOVE_LEFT","MOVE_RIGHT","LOOK_LEFT","LOOK_RIGHT","JUMP","ATTACK","USE","MOVE_FORWARD_LOOK_LEFT","MOVE_FORWARD_LOOK_RIGHT")
    if(a !in allowed){status("أمر غير مدعوم من Groq: $a");return@launch}
    if(!autonomousEnabled||!isActive)return@launch
    if(confidence<0.25){status("المشهد غير واضح؛ لم ينفذ حركة.");return@launch}
    val stage=d.optString("stage",stage0).take(60)
    val objective=d.optString("objective",objective0).take(140)
    val reason=d.optString("reason","").take(120)
    p.edit().putString("stage",stage).putString("objective",objective).putString("observation",d.optString("observation","").take(140)).putString("recent_memory","$a: $reason\n$memory".take(1800)).apply()
    if(a=="WAIT")status("المرحلة $stage • $objective • انتظار") else {status("أمر $a: جارٍ إرسال اللمسة…");perform(a,duration){ok,msg->status(if(ok)"اكتمل $a: $msg" else "لم ينفذ $a: $msg")}}
   }finally{copy.delete()}
  }
 }
 private fun status(s:String){getSharedPreferences("survival_agent",MODE_PRIVATE).edit().putString("status",s).apply();sendBroadcast(Intent(GameControl.ACTION_AGENT_STATUS).setPackage(packageName).putExtra("status",s))}
 private fun size():Pair<Float,Float>{val m=DisplayMetrics();@Suppress("DEPRECATION") (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(m);return m.widthPixels.toFloat() to m.heightPixels.toFloat()}
 private fun stroke(x1:Float,y1:Float,x2:Float,y2:Float,d:Long):GestureDescription.StrokeDescription{
  val (w,h)=size();val path=Path().apply{moveTo(x1*w,y1*h);lineTo(x2*w,y2*h)}
  return GestureDescription.StrokeDescription(path,0L,d.coerceIn(80L,900L))
 }
 private fun perform(a:String,d:Long,done:(Boolean,String)->Unit){
  val b=GestureDescription.Builder();fun tap(x:Float,y:Float)=stroke(x,y,x,y,90L)
  when(a){
   "MOVE_FORWARD"->b.addStroke(stroke(.13f,.84f,.13f,.70f,d))
   "MOVE_BACKWARD"->b.addStroke(stroke(.13f,.84f,.13f,.94f,d))
   "MOVE_LEFT"->b.addStroke(stroke(.13f,.84f,.04f,.84f,d))
   "MOVE_RIGHT"->b.addStroke(stroke(.13f,.84f,.23f,.84f,d))
   "LOOK_LEFT"->b.addStroke(stroke(.79f,.53f,.65f,.53f,d))
   "LOOK_RIGHT"->b.addStroke(stroke(.65f,.53f,.79f,.53f,d))
   "JUMP"->b.addStroke(tap(.92f,.76f))
   "ATTACK"->b.addStroke(tap(.91f,.56f))
   "USE"->b.addStroke(tap(.83f,.56f))
   "MOVE_FORWARD_LOOK_LEFT"->{b.addStroke(stroke(.13f,.84f,.13f,.70f,d));b.addStroke(stroke(.79f,.53f,.65f,.53f,d))}
   "MOVE_FORWARD_LOOK_RIGHT"->{b.addStroke(stroke(.13f,.84f,.13f,.70f,d));b.addStroke(stroke(.65f,.53f,.79f,.53f,d))}
   else->{done(false,"أمر غير معروف");return}
  };dispatch(b.build(),done)
 }
 private fun gesture(kind:String,x1:Float,y1:Float,x2:Float,y2:Float,d:Long){
  val g=GestureDescription.Builder().addStroke(if(kind=="tap")stroke(x1,y1,x1,y1,90L)else stroke(x1,y1,x2,y2,d)).build()
  dispatch(g){ok,msg->status(if(ok)"اختبار الحركة نجح: $msg" else "فشل اختبار الحركة: $msg")}
 }
 private fun dispatch(g:GestureDescription,done:(Boolean,String)->Unit){
  val accepted=dispatchGesture(g,object:GestureResultCallback(){
   override fun onCompleted(description:GestureDescription?){done(true,"Android أكمل الإيماءة.")}
   override fun onCancelled(description:GestureDescription?){done(false,"Android ألغى الإيماءة؛ افحص تداخل اللمس.")}
  },null)
  if(!accepted)done(false,"خدمة Accessibility رفضت الإيماءة.")
 }
 override fun onAccessibilityEvent(event:AccessibilityEvent?)=Unit
 override fun onInterrupt(){status("قاطع Android خدمة التحكم.")}
 override fun onDestroy(){decisionJob?.cancel();scope.cancel();if(receiverRegistered)runCatching{unregisterReceiver(receiver)};super.onDestroy()}
}
