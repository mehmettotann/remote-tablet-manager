package com.remotetablet.manager.agent

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import com.remotetablet.manager.network.InstalledAppInfo
import org.json.JSONObject

object SystemController {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeWakeLock: PowerManager.WakeLock? = null

    @Volatile
    var isStreamingRequested: Boolean = false

    fun getDeviceId(context: Context): String {
        return Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: "tablet_${Build.MODEL.replace(" ", "_")}"
    }

    fun isAccessibilityEnabled(context: Context): Boolean {
        if (RemoteControlAccessibilityService.instance != null) return true
        return try {
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: ""
            enabledServices.contains(context.packageName, ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }

    fun isScreenInteractive(context: Context): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isInteractive
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Kararan / kapanan tablet ekranını uzaktan uyandırır ve canlı bağlantı süresince açık tutar.
     * Ekran zaten açıksa kullanıcının işlemini bölmemek için WakeUpActivity başlatmaz.
     */
    @Suppress("DEPRECATION")
    fun wakeUpScreen(context: Context, performUnlockSwipe: Boolean = false) {
        mainHandler.post {
            try {
                val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                val wasOff = !pm.isInteractive

                if (activeWakeLock?.isHeld != true) {
                    val wl = pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                                PowerManager.ACQUIRE_CAUSES_WAKEUP or
                                PowerManager.ON_AFTER_RELEASE,
                        "remotetablet:RemoteWakeLock"
                    )
                    wl.setReferenceCounted(false)
                    wl.acquire(15 * 60 * 1000L)
                    activeWakeLock = wl
                }

                // Sadece ekran gerçekten kapalıysa WakeUpActivity ile uyandır
                if (wasOff) {
                    val wakeIntent = Intent(context.applicationContext, WakeUpActivity::class.java).apply {
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                        )
                    }
                    context.applicationContext.startActivity(wakeIntent)
                }

                if (performUnlockSwipe) {
                    mainHandler.postDelayed({
                        RemoteControlAccessibilityService.instance?.performSwipeNormalized(
                            startXRatio = 0.5f,
                            startYRatio = 0.85f,
                            endXRatio = 0.5f,
                            endYRatio = 0.18f,
                            durationMs = 300L
                        )
                    }, if (wasOff) 500L else 100L)
                }
            } catch (_: Exception) {
            }
        }
    }

    fun releaseWakeLock() {
        try {
            if (activeWakeLock?.isHeld == true) {
                activeWakeLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    fun getBatteryStatus(context: Context): Pair<Int, Boolean> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: 100
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        return Pair(pct, isCharging)
    }

    fun getVolumePercentage(context: Context): Int {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return (current * 100) / max
    }

    fun setVolumePercentage(context: Context, percent: Int) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = ((percent.coerceIn(0, 100) * max) / 100)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
    }

    fun getBrightness(context: Context): Int {
        return try {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        } catch (e: Exception) {
            128
        }
    }

    fun setBrightness(context: Context, value: Int) {
        try {
            if (Settings.System.canWrite(context)) {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    value.coerceIn(10, 255)
                )
            }
        } catch (_: Exception) {
        }
    }

    fun getLaunchableApps(context: Context): List<InstalledAppInfo> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }
        return resolveInfos
            .mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                val label = ri.loadLabel(pm)?.toString() ?: pkg
                InstalledAppInfo(packageName = pkg, label = label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun launchApp(context: Context, packageName: String): Boolean {
        return try {
            if (!isScreenInteractive(context)) {
                wakeUpScreen(context)
            }
            val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                context.startActivity(launchIntent)
                true
            } else {
                false
            }
        } catch (e: Exception) {
            false
        }
    }

    fun lockScreen(context: Context) {
        releaseWakeLock()
        val acc = RemoteControlAccessibilityService.instance
        if (acc != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            acc.executeSystemAction("LOCK_SCREEN")
            return
        }
        try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admin = KioskDeviceAdminReceiver.getComponentName(context)
            if (dpm.isAdminActive(admin)) {
                dpm.lockNow()
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Gelen tüm uzaktan kontrol komutlarını çalıştırır (Kiosk kilidi olmadan serbest kullanım)
     */
    fun executeCommand(context: Context, commandType: String, payloadJson: String) {
        val payload = try {
            JSONObject(payloadJson)
        } catch (_: Exception) {
            JSONObject()
        }

        when (commandType.uppercase()) {
            "WAKE_SCREEN" -> {
                val unlockSwipe = payload.optBoolean("unlockSwipe", true)
                wakeUpScreen(context, performUnlockSwipe = unlockSwipe)
            }
            "TAP" -> {
                if (!isScreenInteractive(context)) {
                    wakeUpScreen(context, performUnlockSwipe = false)
                }
                val xRatio = payload.optDouble("xRatio", 0.5).toFloat()
                val yRatio = payload.optDouble("yRatio", 0.5).toFloat()
                val duration = payload.optLong("duration", 75L)
                RemoteControlAccessibilityService.instance?.performTapNormalized(xRatio, yRatio, duration)
            }
            "SWIPE" -> {
                if (!isScreenInteractive(context)) {
                    wakeUpScreen(context, performUnlockSwipe = false)
                }
                val startX = payload.optDouble("startXRatio", 0.5).toFloat()
                val startY = payload.optDouble("startYRatio", 0.5).toFloat()
                val endX = payload.optDouble("endXRatio", 0.5).toFloat()
                val endY = payload.optDouble("endYRatio", 0.5).toFloat()
                val duration = payload.optLong("duration", 280L)
                RemoteControlAccessibilityService.instance?.performSwipeNormalized(
                    startX, startY, endX, endY, duration
                )
            }
            "GLOBAL_ACTION" -> {
                if (!isScreenInteractive(context)) {
                    wakeUpScreen(context, performUnlockSwipe = false)
                }
                val action = payload.optString("action", "HOME")
                RemoteControlAccessibilityService.instance?.executeSystemAction(action)
            }
            "LAUNCH_APP" -> {
                val pkg = payload.optString("packageName", "")
                if (pkg.isNotBlank()) {
                    launchApp(context, pkg)
                }
            }
            "SET_VOLUME" -> {
                val level = payload.optInt("level", 50)
                setVolumePercentage(context, level)
            }
            "SET_BRIGHTNESS" -> {
                val level = payload.optInt("level", 128)
                setBrightness(context, level)
            }
            "LOCK_SCREEN" -> {
                lockScreen(context)
            }
            "START_STREAM" -> {
                isStreamingRequested = true
                wakeUpScreen(context, performUnlockSwipe = false)
            }
            "STOP_STREAM" -> {
                isStreamingRequested = false
            }
        }
    }
}
