package com.remotetablet.manager.network

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object ApiClient {
    private const val PREFS_NAME = "remote_tablet_prefs"
    private const val KEY_SERVER_URL = "server_url"
    private const val KEY_API_SECRET = "api_secret"
    private const val KEY_DEVICE_ROLE = "device_role" // "CONTROLLER" or "TABLET"
    private const val KEY_CUSTOM_NAME = "custom_device_name"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .build()

    fun getServerUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_SERVER_URL, "https://your-domain.com/remote/api.php") ?: ""
    }

    fun getApiSecret(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_API_SECRET, "YOUR_API_SECRET_KEY_HERE") ?: ""
    }

    fun getDeviceRole(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_DEVICE_ROLE, "") ?: ""
    }

    fun getCustomDeviceName(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_CUSTOM_NAME, android.os.Build.MODEL) ?: android.os.Build.MODEL
    }

    fun saveSettings(
        context: Context,
        serverUrl: String,
        apiSecret: String,
        role: String,
        deviceName: String
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_SERVER_URL, serverUrl.trim())
            .putString(KEY_API_SECRET, apiSecret.trim())
            .putString(KEY_DEVICE_ROLE, role)
            .putString(KEY_CUSTOM_NAME, deviceName.trim())
            .apply()
    }

    private suspend fun postJson(context: Context, bodyObj: JSONObject): JSONObject? =
        withContext(Dispatchers.IO) {
            val url = getServerUrl(context)
            if (url.isBlank() || !url.startsWith("http")) return@withContext null
            try {
                val secret = getApiSecret(context)
                bodyObj.put("api_key", secret)
                val request = Request.Builder()
                    .url(url)
                    .addHeader("X-Api-Key", secret)
                    .post(bodyObj.toString().toRequestBody(jsonMediaType))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val bodyStr = response.body?.string() ?: return@withContext null
                    JSONObject(bodyStr)
                }
            } catch (e: Exception) {
                null
            }
        }

    /**
     * TELEFON (Kontrolcü): Tüm kayıtlı tabletleri ve durumlarını getirir
     */
    suspend fun listDevices(context: Context): List<TabletDevice> {
        val req = JSONObject().put("action", "list_devices")
        val res = postJson(context, req) ?: return emptyList()
        if (!res.optBoolean("ok")) return emptyList()

        val arr = res.optJSONArray("devices") ?: return emptyList()
        val list = mutableListOf<TabletDevice>()
        for (i in 0 until arr.length()) {
            val d = arr.getJSONObject(i)
            val appsArr = d.optJSONArray("installed_apps") ?: JSONArray()
            val apps = mutableListOf<InstalledAppInfo>()
            for (j in 0 until appsArr.length()) {
                val a = appsArr.getJSONObject(j)
                apps.add(
                    InstalledAppInfo(
                        packageName = a.optString("packageName"),
                        label = a.optString("label")
                    )
                )
            }
            list.add(
                TabletDevice(
                    deviceId = d.optString("device_id"),
                    deviceName = d.optString("device_name", "Tablet"),
                    model = d.optString("model", ""),
                    batteryLevel = d.optInt("battery_level", 100),
                    isCharging = d.optInt("is_charging", 0) == 1,
                    isOnline = d.optBoolean("is_online", false),
                    kioskActive = d.optInt("kiosk_active", 0) == 1,
                    pinnedPackage = d.optString("pinned_package", ""),
                    foregroundApp = d.optString("foreground_app", ""),
                    screenWidth = d.optInt("screen_width", 1280),
                    screenHeight = d.optInt("screen_height", 800),
                    volumeLevel = d.optInt("volume_level", 50),
                    brightnessLevel = d.optInt("brightness_level", 128),
                    installedApps = apps,
                    lastSeen = d.optLong("last_seen", 0L)
                )
            )
        }
        return list
    }

    /**
     * TELEFON -> TABLET: Tek bir tablete veya "ALL" (tüm tabletlere) komut gönderir
     */
    suspend fun sendCommand(
        context: Context,
        targetDeviceId: String,
        commandType: String,
        payload: JSONObject = JSONObject()
    ): Boolean {
        val req = JSONObject()
            .put("action", "send_command")
            .put("target_device_id", targetDeviceId)
            .put("command_type", commandType)
            .put("payload", payload)
        val res = postJson(context, req)
        return res?.optBoolean("ok") == true
    }

    /**
     * WEBRTC SIGNALING: Offer / Answer / ICE Candidate gönderir
     */
    suspend fun sendSignal(
        context: Context,
        senderId: String,
        receiverId: String,
        signalType: String,
        signalData: String
    ): Boolean {
        val req = JSONObject()
            .put("action", "send_signal")
            .put("sender_id", senderId)
            .put("receiver_id", receiverId)
            .put("signal_type", signalType)
            .put("signal_data", signalData)
        val res = postJson(context, req)
        return res?.optBoolean("ok") == true
    }

    /**
     * WEBRTC SIGNALING: Gelen sinyalleri okur
     */
    suspend fun pollSignals(context: Context, receiverId: String): List<WebRtcSignal> {
        val req = JSONObject()
            .put("action", "poll_signals")
            .put("receiver_id", receiverId)
        val res = postJson(context, req) ?: return emptyList()
        val arr = res.optJSONArray("signals") ?: return emptyList()
        return parseSignals(arr)
    }

    /**
     * TABLET: Durum bildirir (Heartbeat) ve bekleyen komutları + WebRTC sinyallerini tek istekte alır
     */
    suspend fun sendHeartbeat(
        context: Context,
        deviceId: String,
        deviceName: String,
        model: String,
        batteryLevel: Int,
        isCharging: Boolean,
        kioskActive: Boolean,
        pinnedPackage: String,
        foregroundApp: String,
        screenWidth: Int,
        screenHeight: Int,
        volumeLevel: Int,
        brightnessLevel: Int,
        installedApps: List<InstalledAppInfo>? = null
    ): Pair<List<RemoteCommand>, List<WebRtcSignal>> {
        val req = JSONObject()
            .put("action", "heartbeat")
            .put("device_id", deviceId)
            .put("device_name", deviceName)
            .put("model", model)
            .put("battery_level", batteryLevel)
            .put("is_charging", isCharging)
            .put("kiosk_active", kioskActive)
            .put("pinned_package", pinnedPackage)
            .put("foreground_app", foregroundApp)
            .put("screen_width", screenWidth)
            .put("screen_height", screenHeight)
            .put("volume_level", volumeLevel)
            .put("brightness_level", brightnessLevel)

        if (installedApps != null) {
            val appsArr = JSONArray()
            installedApps.forEach {
                appsArr.put(
                    JSONObject()
                        .put("packageName", it.packageName)
                        .put("label", it.label)
                )
            }
            req.put("installed_apps", appsArr)
        }

        val res = postJson(context, req) ?: return Pair(emptyList(), emptyList())
        val commands = parseCommands(res.optJSONArray("commands"))
        val signals = parseSignals(res.optJSONArray("signals"))
        return Pair(commands, signals)
    }

    /**
     * TABLET -> SUNUCU: Hızlı ekran karesi yükler ve aynı anda bekleyen tıklama/komutları alır
     */
    suspend fun uploadFrameAndPollCommands(
        context: Context,
        deviceId: String,
        frameBase64: String
    ): List<RemoteCommand> {
        val req = JSONObject()
            .put("action", "upload_frame")
            .put("device_id", deviceId)
            .put("frame_base64", frameBase64)
        val res = postJson(context, req) ?: return emptyList()
        return parseCommands(res.optJSONArray("commands"))
    }

    /**
     * TELEFON <- SUNUCU: Son ekran karesini çeker (WebRTC yedek/fallback veya anlık görüntü için)
     */
    suspend fun fetchLatestFrame(context: Context, deviceId: String): Pair<String, Pair<Int, Int>>? {
        val req = JSONObject()
            .put("action", "get_frame")
            .put("device_id", deviceId)
        val res = postJson(context, req) ?: return null
        if (!res.optBoolean("ok")) return null
        val dev = res.optJSONObject("device") ?: return null
        val base64 = dev.optString("last_frame_base64", "")
        val w = dev.optInt("screen_width", 1280)
        val h = dev.optInt("screen_height", 800)
        return Pair(base64, Pair(w, h))
    }

    private fun parseCommands(arr: JSONArray?): List<RemoteCommand> {
        if (arr == null) return emptyList()
        val list = mutableListOf<RemoteCommand>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            list.add(
                RemoteCommand(
                    id = c.optLong("id"),
                    commandType = c.optString("command_type"),
                    payloadJson = c.optString("payload_json", "{}")
                )
            )
        }
        return list
    }

    private fun parseSignals(arr: JSONArray?): List<WebRtcSignal> {
        if (arr == null) return emptyList()
        val list = mutableListOf<WebRtcSignal>()
        for (i in 0 until arr.length()) {
            val s = arr.getJSONObject(i)
            list.add(
                WebRtcSignal(
                    id = s.optLong("id"),
                    senderId = s.optString("sender_id"),
                    signalType = s.optString("signal_type"),
                    signalData = s.optString("signal_data")
                )
            )
        }
        return list
    }
}
