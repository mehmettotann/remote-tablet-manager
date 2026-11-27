package com.remotetablet.manager.agent

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager

/**
 * Tablet ekranı karardığında veya kilitlendiğinde donanımsal ekranı
 * Android 8 - 15 tüm sürümlerde garantili olarak uyandıran şeffaf aktivite.
 */
class WakeUpActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                km.requestDismissKeyguard(this, null)
            } catch (_: Exception) {
            }
        }

        // Ekran uyandıktan hemen sonra şeffaf aktiviteyi kapat ki alttaki gerçek ekran görünsün
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                finish()
                overridePendingTransition(0, 0)
            } catch (_: Exception) {
            }
        }, 350L)
    }
}
