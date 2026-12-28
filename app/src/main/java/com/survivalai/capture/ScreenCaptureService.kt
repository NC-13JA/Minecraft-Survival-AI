package com.survivalai.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * User-consented continuous screen capture.
 * Frames are downscaled to a maximum 854x480 (landscape) / 480x854 (portrait)
 * and throttled to a target of 10 frames per second.
 */
class ScreenCaptureService : Service() {
    companion object {
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
        const val ACTION_STOP = "com.survivalai.capture.STOP"
        const val ACTION_FRAME_UPDATED = "com.survivalai.capture.FRAME_UPDATED"
        const val EXTRA_FRAME_PATH = "frame_path"
        private const val CHANNEL_ID = "survival_ai_capture"
        private const val NOTIFICATION_ID = 42
        private const val FRAME_INTERVAL_MS = 100L
        private const val MAX_LONG_EDGE = 854
        private const val MAX_SHORT_EDGE = 480
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private val stopping = AtomicBoolean(false)
    private val lastFrameAt = AtomicLong(0L)
    private val frameCount = AtomicLong(0L)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            return START_NOT_STICKY
        }
        val notification = buildNotification("التقاط الشاشة نشط • 10 FPS • 480p")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        if (projection != null) return START_NOT_STICKY

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA) as? Intent
        }
        if (resultCode != android.app.Activity.RESULT_OK || data == null) {
            updateNotification("لم يصل إذن مشاركة الشاشة")
            stopCapture()
            return START_NOT_STICKY
        }
        runCatching { beginCapture(resultCode, data) }.onFailure {
            updateNotification("فشل بدء التقاط الشاشة: ${it.message ?: "خطأ"}")
            stopCapture()
        }
        return START_NOT_STICKY
    }

    private fun beginCapture(resultCode: Int, data: Intent) {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, data)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        worker = HandlerThread("SurvivalAI-ScreenCapture").also { it.start() }
        val handler = Handler(worker!!.looper)
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopCapture() }
        }, handler)

        imageReader?.setOnImageAvailableListener({ reader ->
            // Always drain the reader, even when this frame is skipped by the 10 FPS throttle.
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameAt.get() < FRAME_INTERVAL_MS) {
                image.close()
                return@setOnImageAvailableListener
            }
            lastFrameAt.set(now)
            try {
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * width
                val paddedBitmap = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888)
                paddedBitmap.copyPixelsFromBuffer(plane.buffer)
                val fullBitmap = Bitmap.createBitmap(paddedBitmap, 0, 0, width, height)
                paddedBitmap.recycle()

                val scale = minOf(
                    MAX_LONG_EDGE.toFloat() / maxOf(width, height),
                    MAX_SHORT_EDGE.toFloat() / minOf(width, height),
                    1f
                )
                val outWidth = (width * scale).toInt().coerceAtLeast(1)
                val outHeight = (height * scale).toInt().coerceAtLeast(1)
                val smallBitmap = if (outWidth != width || outHeight != height) {
                    Bitmap.createScaledBitmap(fullBitmap, outWidth, outHeight, true)
                } else fullBitmap
                if (smallBitmap !== fullBitmap) fullBitmap.recycle()

                val latest = File(cacheDir, "survival_ai_latest_480p.jpg")
                val temp = File(cacheDir, "survival_ai_latest_480p.tmp")
                FileOutputStream(temp).use { output ->
                    smallBitmap.compress(Bitmap.CompressFormat.JPEG, 72, output)
                    output.fd.sync()
                }
                smallBitmap.recycle()
                if (!temp.renameTo(latest)) {
                    temp.copyTo(latest, overwrite = true)
                    temp.delete()
                }

                val count = frameCount.incrementAndGet()
                getSharedPreferences("capture_stats", MODE_PRIVATE).edit()
                    .putLong("frame_count", count)
                    .putLong("last_frame_elapsed_ms", now)
                    .putString("latest_frame_path", latest.absolutePath)
                    .apply()
                sendBroadcast(Intent(ACTION_FRAME_UPDATED).setPackage(packageName).apply {
                    putExtra(EXTRA_FRAME_PATH, latest.absolutePath)
                    putExtra("frame_count", count)
                })
                if (count % 10L == 0L) updateNotification("الرؤية نشطة • ${count} إطار • 10 FPS مستهدف")
            } catch (error: Exception) {
                updateNotification("خطأ في معالجة إطار الشاشة: ${error.message ?: "خطأ"}")
            } finally {
                image.close()
            }
        }, handler)

        virtualDisplay = projection?.createVirtualDisplay(
            "SurvivalAI-Screen", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, handler
        ) ?: error("تعذر إنشاء VirtualDisplay")
    }

    private fun buildNotification(message: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "SurvivalAI Screen Capture", NotificationManager.IMPORTANCE_LOW))
            return Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("SurvivalAI • Game Vision")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true)
                .build()
        }
        @Suppress("DEPRECATION")
        return Notification.Builder(this)
            .setContentTitle("SurvivalAI • Game Vision")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun stopCapture() {
        if (!stopping.compareAndSet(false, true)) return
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { projection?.stop() }
        projection = null
        worker?.quitSafely()
        worker = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (!stopping.get()) {
            stopping.set(true)
            runCatching { virtualDisplay?.release() }
            runCatching { imageReader?.close() }
            runCatching { projection?.stop() }
            worker?.quitSafely()
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
