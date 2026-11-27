package com.remotetablet.manager.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlin.math.max

class RemoteControlAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        @Volatile
        var instance: RemoteControlAccessibilityService? = null
            private set

        @Volatile
        var currentForegroundPackage: String = ""
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrBlank()) {
                currentForegroundPackage = pkg
            }
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
    }

    /**
     * Tabletin o anki dönüş yönüne (Yatay/Dikey) göre gerçek fiziksel ekran çözünürlüğünü alır.
     */
    fun getRealScreenDimensions(): Pair<Int, Int> {
        return try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.currentWindowMetrics.bounds
                Pair(bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1))
            } else {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(dm)
                Pair(dm.widthPixels.coerceAtLeast(1), dm.heightPixels.coerceAtLeast(1))
            }
        } catch (_: Exception) {
            val dm = resources.displayMetrics
            Pair(dm.widthPixels.coerceAtLeast(1), dm.heightPixels.coerceAtLeast(1))
        }
    }

    /**
     * Normalized (0.0 .. 1.0) koordinatlarla dokunma (TAP) uygular (Main Thread üzerinde)
     */
    fun performTapNormalized(xRatio: Float, yRatio: Float, durationMs: Long = 75L) {
        mainHandler.post {
            try {
                val (w, h) = getRealScreenDimensions()
                val x = (xRatio.coerceIn(0.001f, 0.999f) * w)
                val y = (yRatio.coerceIn(0.001f, 0.999f) * h)
                val path = Path().apply {
                    moveTo(x, y)
                    lineTo(x + 0.5f, y + 0.5f)
                }
                val stroke = GestureDescription.StrokeDescription(path, 0L, max(40L, durationMs))
                val gesture = GestureDescription.Builder().addStroke(stroke).build()
                dispatchGesture(gesture, null, mainHandler)
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Normalized (0.0 .. 1.0) koordinatlarla kaydırma (SWIPE) uygular (Main Thread üzerinde)
     */
    fun performSwipeNormalized(
        startXRatio: Float,
        startYRatio: Float,
        endXRatio: Float,
        endYRatio: Float,
        durationMs: Long = 280L
    ) {
        mainHandler.post {
            try {
                val (w, h) = getRealScreenDimensions()
                val startX = startXRatio.coerceIn(0.001f, 0.999f) * w
                val startY = startYRatio.coerceIn(0.001f, 0.999f) * h
                val endX = endXRatio.coerceIn(0.001f, 0.999f) * w
                val endY = endYRatio.coerceIn(0.001f, 0.999f) * h
                val path = Path().apply {
                    moveTo(startX, startY)
                    lineTo(endX, endY)
                }
                val stroke = GestureDescription.StrokeDescription(path, 0L, max(80L, durationMs))
                val gesture = GestureDescription.Builder().addStroke(stroke).build()
                dispatchGesture(gesture, null, mainHandler)
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Sistem tuşlarını (BACK, HOME, RECENTS, NOTIFICATIONS, LOCK_SCREEN) tetikler
     */
    fun executeSystemAction(actionName: String) {
        mainHandler.post {
            try {
                when (actionName.uppercase()) {
                    "BACK" -> performGlobalAction(GLOBAL_ACTION_BACK)
                    "HOME" -> performGlobalAction(GLOBAL_ACTION_HOME)
                    "RECENTS" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
                    "NOTIFICATIONS" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                    "LOCK_SCREEN" -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }
}
