package com.remotetablet.manager.agent

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import androidx.core.app.NotificationCompat
import com.remotetablet.manager.network.ApiClient
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

class ScreenCaptureService : Service() {

    companion object {
        const val ACTION_START = "com.remotetablet.manager.START_AGENT"
        const val ACTION_STOP = "com.remotetablet.manager.STOP_AGENT"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var hasScreenCapture: Boolean = false
            private set

        @Volatile
        var uploadedFrameCount: Int = 0
            private set
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var loopsStarted = false
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var captureWidth = 720
    private var captureHeight = 1152
    private var captureDensity = 160

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundNotification()
        isRunning = true

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode == Activity.RESULT_OK && resultData != null) {
            setupMediaProjection(resultCode, resultData)
        }

        if (!loopsStarted) {
            loopsStarted = true
            startAgentLoops()
        }
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "tablet_agent_channel"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Tablet Uzaktan Yönetim Servisi",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Tablet Yönetim & Ekran Servisi Aktif")
            .setContentText("Canlı ekran paylaşımı ve uzaktan kontrol çalışıyor...")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                1001,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(1001, notification)
        }
    }

    private fun setupMediaProjection(resultCode: Int, data: Intent) {
        try {
            virtualDisplay?.release()
            imageReader?.close()
            mediaProjection?.stop()

            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = mpm.getMediaProjection(resultCode, data) ?: return
            mediaProjection = proj

            proj.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    hasScreenCapture = false
                }
            }, mainHandler)

            val dm = resources.displayMetrics
            val scale = 0.55f
            captureWidth = ((dm.widthPixels * scale).toInt() / 2) * 2
            captureHeight = ((dm.heightPixels * scale).toInt() / 2) * 2
            captureDensity = dm.densityDpi

            imageReader = ImageReader.newInstance(
                captureWidth.coerceAtLeast(320),
                captureHeight.coerceAtLeast(320),
                PixelFormat.RGBA_8888,
                2
            )

            virtualDisplay = proj.createVirtualDisplay(
                "RemoteTabletScreen",
                captureWidth.coerceAtLeast(320),
                captureHeight.coerceAtLeast(320),
                captureDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader?.surface,
                null,
                mainHandler
            )
            hasScreenCapture = true
        } catch (e: Exception) {
            hasScreenCapture = false
        }
    }

    private fun startAgentLoops() {
        val deviceId = SystemController.getDeviceId(this)

        // 1. Heartbeat & Komut Döngüsü
        serviceScope.launch {
            var tickCount = 0
            while (isActive && isRunning) {
                try {
                    val (battery, charging) = SystemController.getBatteryStatus(applicationContext)
                    val dm = resources.displayMetrics
                    val apps = if (tickCount % 20 == 0) {
                        SystemController.getLaunchableApps(applicationContext)
                    } else null

                    val (commands, _) = ApiClient.sendHeartbeat(
                        context = applicationContext,
                        deviceId = deviceId,
                        deviceName = ApiClient.getCustomDeviceName(applicationContext),
                        model = Build.MODEL,
                        batteryLevel = battery,
                        isCharging = charging,
                        kioskActive = false,
                        pinnedPackage = "",
                        foregroundApp = RemoteControlAccessibilityService.currentForegroundPackage,
                        screenWidth = dm.widthPixels,
                        screenHeight = dm.heightPixels,
                        volumeLevel = SystemController.getVolumePercentage(applicationContext),
                        brightnessLevel = SystemController.getBrightness(applicationContext),
                        installedApps = apps
                    )

                    commands.forEach { cmd ->
                        SystemController.executeCommand(applicationContext, cmd.commandType, cmd.payloadJson)
                    }

                    tickCount++
                } catch (_: Exception) {
                }
                delay(1000L)
            }
        }

        // 2. Kesintisiz Canlı Ekran Akışı Döngüsü (Doğrudan Sunucuya Yükler ve Komutları Alır)
        serviceScope.launch {
            var cachedFrame: String? = null
            var lastSentTime = 0L
            while (isActive && isRunning) {
                if (hasScreenCapture) {
                    val newFrame = captureCurrentFrameBase64(quality = 50)
                    if (newFrame != null) {
                        cachedFrame = newFrame
                    }
                    val now = System.currentTimeMillis()
                    val frameToUpload = newFrame ?: if (now - lastSentTime >= 1000L) cachedFrame else null

                    if (frameToUpload != null) {
                        lastSentTime = now
                        val cmds = ApiClient.uploadFrameAndPollCommands(
                            context = applicationContext,
                            deviceId = deviceId,
                            frameBase64 = frameToUpload
                        )
                        uploadedFrameCount++
                        cmds.forEach { cmd ->
                            SystemController.executeCommand(applicationContext, cmd.commandType, cmd.payloadJson)
                        }
                        delay(110L)
                    } else {
                        delay(60L)
                    }
                } else {
                    delay(300L)
                }
            }
        }
    }

    private fun captureCurrentFrameBase64(quality: Int): String? {
        val reader = imageReader ?: return null
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            val width = image.width
            val height = image.height
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * width

            val bitmapWidth = width + rowPadding / pixelStride
            val rawBitmap = Bitmap.createBitmap(bitmapWidth, height, Bitmap.Config.ARGB_8888)
            rawBitmap.copyPixelsFromBuffer(buffer)

            val cropped = if (bitmapWidth != width) {
                Bitmap.createBitmap(rawBitmap, 0, 0, width, height)
            } else {
                rawBitmap
            }

            val out = ByteArrayOutputStream()
            cropped.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (cropped !== rawBitmap) cropped.recycle()
            rawBitmap.recycle()

            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        } finally {
            try {
                image.close()
            } catch (_: Exception) {
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        hasScreenCapture = false
        loopsStarted = false
        serviceScope.cancel()
        SystemController.releaseWakeLock()
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
        super.onDestroy()
    }
}
