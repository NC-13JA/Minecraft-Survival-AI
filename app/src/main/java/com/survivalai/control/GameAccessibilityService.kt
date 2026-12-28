package com.survivalai.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

class GameAccessibilityService : AccessibilityService() {
    private var receiverRegistered = false

    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != GameControl.ACTION_GESTURE) return
            executeGesture(
                kind = intent.getStringExtra(GameControl.EXTRA_KIND) ?: return,
                x1 = intent.getFloatExtra(GameControl.EXTRA_X1, 0.5f),
                y1 = intent.getFloatExtra(GameControl.EXTRA_Y1, 0.5f),
                x2 = intent.getFloatExtra(GameControl.EXTRA_X2, 0.5f),
                y2 = intent.getFloatExtra(GameControl.EXTRA_Y2, 0.5f),
                duration = intent.getLongExtra(GameControl.EXTRA_DURATION, 300L)
            )
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val filter = IntentFilter(GameControl.ACTION_GESTURE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(commandReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(commandReceiver, filter)
        }
        receiverRegistered = true
    }

    private fun executeGesture(kind: String, x1: Float, y1: Float, x2: Float, y2: Float, duration: Long) {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val startX = x1 * metrics.widthPixels
        val startY = y1 * metrics.heightPixels
        val endX = x2 * metrics.widthPixels
        val endY = y2 * metrics.heightPixels
        val path = Path().apply {
            moveTo(startX, startY)
            if (kind == "swipe") lineTo(endX, endY)
        }
        val strokeDuration = when (kind) {
            "tap" -> 80L
            else -> duration.coerceIn(80L, 3_500L)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, strokeDuration))
            .build()
        dispatchGesture(gesture, null, null)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (receiverRegistered) runCatching { unregisterReceiver(commandReceiver) }
        receiverRegistered = false
        super.onDestroy()
    }
}
