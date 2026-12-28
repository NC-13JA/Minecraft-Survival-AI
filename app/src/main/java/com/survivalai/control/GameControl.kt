package com.survivalai.control

import android.content.Context
import android.content.Intent

/**
 * Internal command bridge for the enabled GameAccessibilityService.
 * Coordinates are normalized to the current display dimensions (0..1).
 */
object GameControl {
    const val ACTION_GESTURE = "com.survivalai.action.GAME_GESTURE"
    const val ACTION_AGENT_CONTROL = "com.survivalai.action.AGENT_CONTROL"
    const val ACTION_AGENT_STATUS = "com.survivalai.action.AGENT_STATUS"
    const val EXTRA_ENABLED = "enabled"
    const val EXTRA_KIND = "kind"
    const val EXTRA_X1 = "x1"
    const val EXTRA_Y1 = "y1"
    const val EXTRA_X2 = "x2"
    const val EXTRA_Y2 = "y2"
    const val EXTRA_DURATION = "duration"

    fun setAutonomous(context: Context, enabled: Boolean) {
        context.getSharedPreferences("survival_agent", Context.MODE_PRIVATE)
            .edit().putBoolean("enabled", enabled).apply()
        context.sendBroadcast(Intent(ACTION_AGENT_CONTROL).setPackage(context.packageName)
            .putExtra(EXTRA_ENABLED, enabled))
    }

    fun tap(context: Context, x: Float, y: Float) =
        send(context, "tap", x, y, x, y, 90L)

    fun hold(context: Context, x: Float, y: Float, durationMs: Long = 650L) =
        send(context, "hold", x, y, x, y, durationMs.coerceIn(100L, 3_500L))

    fun swipe(context: Context, fromX: Float, fromY: Float, toX: Float, toY: Float, durationMs: Long = 350L) =
        send(context, "swipe", fromX, fromY, toX, toY, durationMs.coerceIn(80L, 3_500L))

    private fun send(context: Context, kind: String, x1: Float, y1: Float, x2: Float, y2: Float, duration: Long) {
        val intent = Intent(ACTION_GESTURE).setPackage(context.packageName).apply {
            putExtra(EXTRA_KIND, kind)
            putExtra(EXTRA_X1, x1.coerceIn(0f, 1f))
            putExtra(EXTRA_Y1, y1.coerceIn(0f, 1f))
            putExtra(EXTRA_X2, x2.coerceIn(0f, 1f))
            putExtra(EXTRA_Y2, y2.coerceIn(0f, 1f))
            putExtra(EXTRA_DURATION, duration)
        }
        context.sendBroadcast(intent)
    }
}
