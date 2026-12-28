package com.survivalai.overlay
import android.app.*
import android.content.*
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.*
import android.widget.*
import com.survivalai.control.GameControl

class OverlayService:Service(){
 private var wm:WindowManager?=null;private var panel:LinearLayout?=null;private var params:WindowManager.LayoutParams?=null
 private var minimized=false;private var pinned=false;private var settings=false
 private var width=250;private var height=420;private var alpha=96;private var statusText:TextView?=null;private var registered=false
 private val prefs by lazy{getSharedPreferences("overlay_settings",MODE_PRIVATE)}
 private val statusReceiver=object:BroadcastReceiver(){override fun onReceive(c:Context?,i:Intent?){statusText?.text=i?.getStringExtra("status")?:""}}
 override fun onCreate(){super.onCreate();notifyForeground()
  if(Build.VERSION.SDK_INT>=23&&!android.provider.Settings.canDrawOverlays(this)){stopSelf();return}
  val f=IntentFilter(GameControl.ACTION_AGENT_STATUS)
  if(Build.VERSION.SDK_INT>=33)registerReceiver(statusReceiver,f,Context.RECEIVER_NOT_EXPORTED)else @Suppress("DEPRECATION") registerReceiver(statusReceiver,f)
  registered=true;wm=getSystemService(WINDOW_SERVICE) as WindowManager
  width=prefs.getInt("width",250).coerceIn(210,340);height=prefs.getInt("height",420).coerceIn(300,700);alpha=prefs.getInt("alpha",96).coerceIn(55,100);pinned=prefs.getBoolean("pinned",false)
  panel=build();val type=if(Build.VERSION.SDK_INT>=26)WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
  params=WindowManager.LayoutParams(dp(width),dp(height),type,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.END;x=dp(10);y=dp(80)}
  wm?.addView(panel,params)
 }
 private fun build():LinearLayout{
  statusText=null
  val root=LinearLayout(this).apply{orientation=1;setPadding(dp(10),dp(8),dp(10),dp(10));background=GradientDrawable().apply{setColor(Color.rgb(8,25,40));cornerRadius=dp(18).toFloat();setStroke(dp(2),Color.rgb(52,190,125))};this.alpha=alpha/100f}
  if(minimized){root.addView(TextView(this).apply{text="⚔";textSize=26f;gravity=Gravity.CENTER;setTextColor(-1);setOnClickListener{minimized=false;rebuild()}},LinearLayout.LayoutParams(-1,-1));return root}
  val header=LinearLayout(this).apply{orientation=0;gravity=Gravity.CENTER_VERTICAL}
  val title=TextView(this).apply{text="⚔ SURVIVAL AI";textSize=13f;setTextColor(-1);setPadding(dp(5),dp(5),dp(4),dp(5))}
  header.addView(title,LinearLayout.LayoutParams(0,dp(40),1f));drag(title)
  header.addView(control("−"){minimized=true;rebuild()});header.addView(control("＋"){width=330;height=600;saveSize();rebuild()})
  header.addView(control(if(pinned)"📌" else "📍"){pinned=!pinned;prefs.edit().putBoolean("pinned",pinned).apply();rebuild()})
  header.addView(control("⚙"){settings=!settings;rebuild()});root.addView(header)
  root.addView(TextView(this).apply{text="أوامر اللعبة فقط • Bedrock";textSize=9f;setTextColor(0xffa4c7d8.toInt())})
  if(settings)addSettings(root)
  val scroll=ScrollView(this);val list=LinearLayout(this).apply{orientation=1}
  list.addView(section("اللعبة"));list.addView(button("فتح Minecraft",0xff1d824d.toInt()){launchGame()})
  list.addView(section("الرؤية"));list.addView(button("بدء التقاط الشاشة • 480p",0xff236996.toInt()){requestCapture()})
  list.addView(button("إيقاف التقاط الشاشة",0xff66504a.toInt()){startService(Intent(this,com.survivalai.capture.ScreenCaptureService::class.java).setAction(com.survivalai.capture.ScreenCaptureService.ACTION_STOP));setStatus("أُرسل طلب إيقاف الرؤية.")})
  list.addView(section("التحكم"));list.addView(button("اختبار حركة للأمام",0xff356c58.toInt()){
   if(!GameControl.isAccessibilityEnabled(this)){setStatus("خدمة التحكم معطّلة. فعّل Survival AI Game Control في Accessibility.");openAccessibility()}
   else{setStatus("أُرسل اختبار الحركة؛ ننتظر رد Android.");GameControl.testMoveForward(this)}
  })
  list.addView(button("تفعيل خدمة التحكم",0xff356c58.toInt()){openAccessibility()})
  list.addView(section("اللاعب المستقل"));list.addView(button("▶ تشغيل اللاعب",0xff16864f.toInt()){
   if(!GameControl.isAccessibilityEnabled(this)){setStatus("فعّل خدمة التحكم أولاً.");openAccessibility()}
   else if(com.survivalai.security.ApiKeyStore.read(this).isNullOrBlank())setStatus("احفظ مفتاح Groq API في التطبيق الرئيسي أولاً.")
   else{GameControl.setAutonomous(this,true);setStatus("الوكيل يعمل. تأكد من تشغيل الرؤية.")}
  })
  list.addView(button("■ إيقاف اللاعب",0xff9b4038.toInt()){GameControl.setAutonomous(this,false);setStatus("تم طلب إيقاف اللاعب.")})
  list.addView(section("التشخيص"));statusText=TextView(this).apply{text=prefs.getString("status",getSharedPreferences("survival_agent",MODE_PRIVATE).getString("status","جاهز."))?:"جاهز.";textSize=11f;setTextColor(0xff91e2ae.toInt());setPadding(dp(8),dp(12),dp(8),dp(8))}
  list.addView(statusText)
  list.addView(button("فتح المساعد النصي",0xff267491.toInt()){packageManager.getLaunchIntentForPackage(packageName)?.let{it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP);startActivity(it)}})
  scroll.addView(list);root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));return root
 }
 private fun setStatus(s:String){statusText?.text=s;getSharedPreferences("survival_agent",MODE_PRIVATE).edit().putString("status",s).apply()}
 private fun openAccessibility(){runCatching{startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}}
 private fun requestCapture(){val i=packageManager.getLaunchIntentForPackage(packageName)?:return setStatus("تعذر فتح التطبيق الرئيسي.");i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP);i.putExtra("com.survivalai.EXTRA_CAPTURE_SCREEN",true);startActivity(i)}
 private fun launchGame(){val i=packageManager.getLaunchIntentForPackage("com.mojang.minecraftpe");if(i==null)setStatus("Minecraft Bedrock غير مثبتة.")else{ i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(i)}}
 private fun addSettings(root:LinearLayout){root.addView(section("إعدادات النافذة"));setting(root,"العرض",210,340,width-210){width=210+it;saveSize();resize()};setting(root,"الارتفاع",300,700,height-300){height=300+it;saveSize();resize()};setting(root,"الشفافية",55,100,alpha-55){alpha=55+it;prefs.edit().putInt("alpha",alpha).apply();panel?.alpha=alpha/100f}}
 private fun setting(root:LinearLayout,label:String,min:Int,max:Int,initial:Int,change:(Int)->Unit){root.addView(TextView(this).apply{text=label;textSize=10f;setTextColor(-1)});root.addView(SeekBar(this).apply{this.max=max-min;progress=initial;setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,p:Int,u:Boolean){if(u)change(p)};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){}})})}
 private fun button(label:String,color:Int,action:()->Unit)=Button(this).apply{text=label;textSize=10f;isAllCaps=false;setTextColor(-1);minHeight=dp(40);setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));setOnClickListener{action()}}
 private fun section(s:String)=TextView(this).apply{text=s;textSize=11f;setTextColor(0xff6fe1a0.toInt());setPadding(dp(7),dp(9),dp(7),dp(2))}
 private fun control(s:String,action:()->Unit)=TextView(this).apply{text=s;textSize=17f;gravity=Gravity.CENTER;setTextColor(-1);setPadding(dp(5),dp(7),dp(5),dp(7));setOnClickListener{action()}}
 private fun rebuild(){val p=params;panel?.let{runCatching{wm?.removeView(it)}};panel=build();if(p!=null){p.width=dp(if(minimized)58 else width);p.height=dp(if(minimized)58 else height);wm?.addView(panel,p)}}
 private fun resize(){params?.let{it.width=dp(width);it.height=dp(height);wm?.updateViewLayout(panel,it)}}
 private fun saveSize(){prefs.edit().putInt("width",width).putInt("height",height).apply()}
 private fun drag(v:View){var sx=0;var sy=0;var tx=0f;var ty=0f;v.setOnTouchListener{_,e->val p=params?:return@setOnTouchListener false;when(e.action){MotionEvent.ACTION_DOWN->{sx=p.x;sy=p.y;tx=e.rawX;ty=e.rawY;true};MotionEvent.ACTION_MOVE->{if(!pinned){p.x=(sx-(e.rawX-tx).toInt()).coerceAtLeast(0);p.y=(sy+(e.rawY-ty).toInt()).coerceAtLeast(0);wm?.updateViewLayout(panel,p)};true};MotionEvent.ACTION_UP->true;else->true}}}
 private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
 private fun notifyForeground(){val m=getSystemService(NotificationManager::class.java);if(Build.VERSION.SDK_INT>=26)m.createNotificationChannel(NotificationChannel("survival_ai_overlay","SurvivalAI Overlay",NotificationManager.IMPORTANCE_LOW));val n=if(Build.VERSION.SDK_INT>=26)Notification.Builder(this,"survival_ai_overlay").setContentTitle("SurvivalAI يعمل").setSmallIcon(android.R.drawable.ic_dialog_info).build()else @Suppress("DEPRECATION") Notification.Builder(this).setContentTitle("SurvivalAI يعمل").setSmallIcon(android.R.drawable.ic_dialog_info).build();startForeground(41,n)}
 override fun onDestroy(){if(registered)runCatching{unregisterReceiver(statusReceiver)};panel?.let{runCatching{wm?.removeView(it)}};super.onDestroy()}
 override fun onBind(i:Intent?):IBinder?=null
}
