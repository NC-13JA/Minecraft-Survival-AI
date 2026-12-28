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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * Accessibility bridge and conservative visual-action loop.
 * User must explicitly enable the service and autonomous mode.
 */
class GameAccessibilityService : AccessibilityService() {
    private var receiverRegistered = false
    private var autonomousEnabled = false
    private var lastDecisionAt = 0L
    private var decisionJob: Job? = null
    private val agentScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                GameControl.ACTION_GESTURE -> executeGesture(
                    kind = intent.getStringExtra(GameControl.EXTRA_KIND) ?: return,
                    x1 = intent.getFloatExtra(GameControl.EXTRA_X1, 0.5f),
                    y1 = intent.getFloatExtra(GameControl.EXTRA_Y1, 0.5f),
                    x2 = intent.getFloatExtra(GameControl.EXTRA_X2, 0.5f),
                    y2 = intent.getFloatExtra(GameControl.EXTRA_Y2, 0.5f),
                    duration = intent.getLongExtra(GameControl.EXTRA_DURATION, 300L)
                )
                GameControl.ACTION_AGENT_CONTROL -> {
                    autonomousEnabled = intent.getBooleanExtra(GameControl.EXTRA_ENABLED, false)
                    if (autonomousEnabled) setAgentStatus("اللاعب المستقل نشط؛ ينتظر إطار الشاشة.")
                    else {
                        decisionJob?.cancel()
                        setAgentStatus("تم إيقاف اللعب المستقل.")
                    }
                }
                com.survivalai.capture.ScreenCaptureService.ACTION_FRAME_UPDATED -> {
                    if (autonomousEnabled) {
                        val path = intent.getStringExtra(com.survivalai.capture.ScreenCaptureService.EXTRA_FRAME_PATH)
                        if (!path.isNullOrBlank()) maybeThink(File(path))
                    }
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val filter = IntentFilter().apply {
            addAction(GameControl.ACTION_GESTURE)
            addAction(GameControl.ACTION_AGENT_CONTROL)
            addAction(com.survivalai.capture.ScreenCaptureService.ACTION_FRAME_UPDATED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(commandReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(commandReceiver, filter)
        }
        receiverRegistered = true
        autonomousEnabled = getSharedPreferences("survival_agent", MODE_PRIVATE).getBoolean("enabled", false)
        setAgentStatus(if (autonomousEnabled) "خدمة التحكم جاهزة؛ شغّل التقاط الشاشة." else "خدمة التحكم جاهزة.")
    }

    private fun maybeThink(frame: File) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastDecisionAt < 2_200L || decisionJob?.isActive == true) return
        if (!frame.exists() || frame.length() == 0L) return
        lastDecisionAt = now

        val apiKey = ApiKeyStore.read(this)
        if (apiKey.isNullOrBlank()) {
            autonomousEnabled = false
            getSharedPreferences("survival_agent", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            setAgentStatus("أدخل مفتاح Groq API في التطبيق قبل تشغيل اللاعب المستقل.")
            return
        }

        val prefs = getSharedPreferences("survival_world", MODE_PRIVATE)
        val context = "Minecraft Bedrock على هاتف Android. Seed: ${prefs.getString("seed", "غير معروف")}. " +
            "الهدف النهائي: إنهاء اللعبة وهزيمة Ender Dragon. " +
            "الهدف الحالي: ${prefs.getString("goal", "التقدم في Survival")}. " +
            "إحداثيات اللاعب المدخلة: X=${prefs.getString("x", "?")}, Y=${prefs.getString("y", "?")}, Z=${prefs.getString("z", "?")}."
        val memoryPrefs = getSharedPreferences("survival_agent", MODE_PRIVATE)
        val memory = memoryPrefs.getString("recent_memory", "لا توجد أفعال سابقة.") ?: "لا توجد أفعال سابقة."
        val previousStage = memoryPrefs.getString("stage", "SURVIVAL") ?: "SURVIVAL"
        val previousObjective = memoryPrefs.getString("objective", "استكشف بأمان واجمع الموارد الأساسية") ?: "استكشف بأمان واجمع الموارد الأساسية"
        val planningContext = context + " المرحلة الحالية: " + previousStage + ". الهدف السابق: " + previousObjective

        decisionJob = agentScope.launch {
            setAgentStatus("يفحص المشهد ويختار الحركة التالية…")
            val decision = GroqClient.decideAction(apiKey, frame, planningContext, memory).getOrElse {
                setAgentStatus("تعذر اتخاذ قرار: ${it.message ?: "خطأ اتصال"}")
                return@launch
            }
            val action = decision.optString("action", "WAIT").uppercase()
            val duration = decision.optLong("duration_ms", 400L).coerceIn(180L, 850L)
            val reason = decision.optString("reason", "لا يوجد تفسير")
            val stage = decision.optString("stage", previousStage).take(80)
            val objective = decision.optString("objective", previousObjective).take(180)
            val observation = decision.optString("observation", "").take(180)
            val confidence = decision.optDouble("confidence", 0.0).coerceIn(0.0, 1.0)
            val allowed = setOf(
                "WAIT", "MOVE_FORWARD", "MOVE_BACKWARD", "MOVE_LEFT", "MOVE_RIGHT",
                "LOOK_LEFT", "LOOK_RIGHT", "JUMP", "ATTACK", "USE",
                "MOVE_FORWARD_LOOK_LEFT", "MOVE_FORWARD_LOOK_RIGHT"
            )
            if (!allowed.contains(action)) {
                setAgentStatus("تجاهل أمر غير معروف من النموذج.")
                return@launch
            }
            if (!autonomousEnabled) return@launch
            if (confidence < 0.35) {
                setAgentStatus("الثقة منخفضة؛ يتوقف اللاعب لحين وضوح المشهد.")
                return@launch
            }
            if (action != "WAIT") performGameAction(action, duration)
            val line = "$action (${duration}ms): $reason [${"%.2f".format(confidence)}]"
            val updated = (listOf(line) + memory.lines().filter { it.isNotBlank() }).take(6).joinToString("\n")
            memoryPrefs.edit()
                .putString("recent_memory", updated)
                .putString("stage", stage)
                .putString("objective", objective)
                .putString("observation", observation)
                .apply()
            setAgentStatus("المرحلة: $stage • الهدف: $objective • القرار: $action")
        }
    }

    private fun setAgentStatus(value: String) {
        getSharedPreferences("survival_agent", MODE_PRIVATE).edit().putString("status", value).apply()
        sendBroadcast(Intent(GameControl.ACTION_AGENT_STATUS).setPackage(packageName).putExtra("status", value))
    }

    private fun performGameAction(action: String, duration: Long) {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()
        fun point(x: Float, y: Float) = Pair(x * w, y * h)
        fun stroke(fromX: Float, fromY: Float, toX: Float, toY: Float, time: Long): GestureDescription.StrokeDescription {
            val a = point(fromX, fromY)
            val b = point(toX, toY)
            val path = Path().apply { moveTo(a.first, a.second); lineTo(b.first, b.second) }
            return GestureDescription.StrokeDescription(path, 0L, time.coerceIn(80L, 850L))
        }
        fun tap(x: Float, y: Float) = stroke(x, y, x, y, 85L)

        val builder = GestureDescription.Builder()
        when (action) {
            "MOVE_FORWARD" -> builder.addStroke(stroke(0.16f, 0.82f, 0.16f, 0.72f, duration))
            "MOVE_BACKWARD" -> builder.addStroke(stroke(0.16f, 0.82f, 0.16f, 0.92f, duration))
            "MOVE_LEFT" -> builder.addStroke(stroke(0.16f, 0.82f, 0.07f, 0.82f, duration))
            "MOVE_RIGHT" -> builder.addStroke(stroke(0.16f, 0.82f, 0.25f, 0.82f, duration))
            "LOOK_LEFT" -> builder.addStroke(stroke(0.78f, 0.53f, 0.64f, 0.53f, duration))
            "LOOK_RIGHT" -> builder.addStroke(stroke(0.64f, 0.53f, 0.78f, 0.53f, duration))
            "JUMP" -> builder.addStroke(tap(0.91f, 0.76f))
            "ATTACK" -> builder.addStroke(tap(0.90f, 0.56f))
            "USE" -> builder.addStroke(tap(0.82f, 0.56f))
            "MOVE_FORWARD_LOOK_LEFT" -> {
                builder.addStroke(stroke(0.16f, 0.82f, 0.16f, 0.72f, duration))
                builder.addStroke(stroke(0.78f, 0.53f, 0.64f, 0.53f, duration))
            }
            "MOVE_FORWARD_LOOK_RIGHT" -> {
                builder.addStroke(stroke(0.16f, 0.82f, 0.16f, 0.72f, duration))
                builder.addStroke(stroke(0.64f, 0.53f, 0.78f, 0.53f, duration))
            }
            else -> return
        }
        dispatchGesture(builder.build(), null, null)
    }

    private fun executeGesture(kind: String, x1: Float, y1: Float, x2: Float, y2: Float, duration: Long) {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val path = Path().apply {
            moveTo(x1 * metrics.widthPixels, y1 * metrics.heightPixels)
            if (kind == "swipe") lineTo(x2 * metrics.widthPixels, y2 * metrics.heightPixels)
        }
        val strokeDuration = if (kind == "tap") 80L else duration.coerceIn(80L, 3_500L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, strokeDuration))
            .build()
        dispatchGesture(gesture, null, null)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        decisionJob?.cancel()
        agentScope.cancel()
        if (receiverRegistered) runCatching { unregisterReceiver(commandReceiver) }
        receiverRegistered = false
        super.onDestroy()
    }
}
