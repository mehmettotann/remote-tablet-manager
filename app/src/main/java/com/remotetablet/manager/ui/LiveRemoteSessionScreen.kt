package com.remotetablet.manager.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.remotetablet.manager.agent.SystemController
import com.remotetablet.manager.network.ApiClient
import com.remotetablet.manager.network.TabletDevice
import com.remotetablet.manager.webrtc.WebRtcSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveRemoteSessionScreen(
    device: TabletDevice,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var receivedFrameCount by remember { mutableIntStateOf(0) }
    var lastTouchPoint by remember { mutableStateOf<Offset?>(null) }
    var statusToast by remember { mutableStateOf<String?>(null) }

    var showAppsSheet by remember { mutableStateOf(false) }
    var showSystemSheet by remember { mutableStateOf(false) }

    var volumeSlider by remember { mutableFloatStateOf(device.volumeLevel.toFloat()) }
    var brightnessSlider by remember { mutableFloatStateOf(device.brightnessLevel.toFloat()) }

    fun decodeAndSetFrame(base64Str: String) {
        if (base64Str.isBlank()) return
        scope.launch(Dispatchers.Default) {
            try {
                val bytes = Base64.decode(base64Str, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    val img = bmp.asImageBitmap()
                    withContext(Dispatchers.Main) {
                        currentBitmap = img
                        receivedFrameCount++
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun dispatchRemoteCommand(type: String, payload: JSONObject = JSONObject()) {
        scope.launch {
            ApiClient.sendCommand(context, device.deviceId, type, payload)
        }
    }

    // Dokunma halkasını kısa süre gösterip gizle
    LaunchedEffect(lastTouchPoint) {
        if (lastTouchPoint != null) {
            delay(350L)
            lastTouchPoint = null
        }
    }

    DisposableEffect(device.deviceId) {
        scope.launch {
            ApiClient.sendCommand(context, device.deviceId, "START_STREAM")
            ApiClient.sendCommand(
                context,
                device.deviceId,
                "WAKE_SCREEN",
                JSONObject().put("unlockSwipe", false)
            )
        }
        onDispose {
        }
    }

    LaunchedEffect(device.deviceId) {
        var lastHash = 0
        while (isActive) {
            val frameResult = ApiClient.fetchLatestFrame(context, device.deviceId)
            if (frameResult != null && frameResult.first.isNotBlank()) {
                val h = frameResult.first.hashCode()
                if (h != lastHash || currentBitmap == null) {
                    lastHash = h
                    decodeAndSetFrame(frameResult.first)
                }
            }
            delay(120L)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(device.deviceName, fontWeight = FontWeight.Bold)
                        Text(
                            text = statusToast ?: "🟢 Canlı Akış (Kare #$receivedFrameCount)",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF2E7D32)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Geri")
                    }
                },
                actions = {
                    // Ekranı Uyandır & Kilidi Kaydırarak Aç Butonu
                    TextButton(
                        onClick = {
                            statusToast = "Ekran uyandırılıyor..."
                            dispatchRemoteCommand(
                                "WAKE_SCREEN",
                                JSONObject().put("unlockSwipe", true)
                            )
                        }
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ekranı Aç")
                    }

                    // Kiosk / Uygulama Seçici
                    IconButton(onClick = { showAppsSheet = true }) {
                        Icon(Icons.Default.Menu, contentDescription = "Uygulamalar ve Kiosk")
                    }
                    // Ses / Parlaklık / Sistem Ayarları
                    IconButton(onClick = { showSystemSheet = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Sistem Ayarları")
                    }
                }
            )
        },
        bottomBar = {
            // Sistem Gezinme Çubuğu (Geri, Ana Ekran, Son Uygulamalar, Bildirimler, Uyandır, Kilitle)
            Surface(tonalElevation = 6.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp, horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        statusToast = "Geri tuşu gönderildi"
                        dispatchRemoteCommand("GLOBAL_ACTION", JSONObject().put("action", "BACK"))
                    }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Geri Tuşu")
                    }

                    IconButton(onClick = {
                        statusToast = "Ana ekran tuşu gönderildi"
                        dispatchRemoteCommand("GLOBAL_ACTION", JSONObject().put("action", "HOME"))
                    }) {
                        Icon(Icons.Default.Home, contentDescription = "Ana Ekran")
                    }

                    IconButton(onClick = {
                        statusToast = "Son uygulamalar gönderildi"
                        dispatchRemoteCommand("GLOBAL_ACTION", JSONObject().put("action", "RECENTS"))
                    }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Son Uygulamalar")
                    }

                    IconButton(onClick = {
                        statusToast = "Bildirim paneli açıldı"
                        dispatchRemoteCommand("GLOBAL_ACTION", JSONObject().put("action", "NOTIFICATIONS"))
                    }) {
                        Icon(Icons.Default.Notifications, contentDescription = "Bildirim Paneli")
                    }

                    // Ekranı Uyandır (Kararan ekranı açar + yukarı kaydırır)
                    IconButton(onClick = {
                        statusToast = "Ekran uyandırıldı"
                        dispatchRemoteCommand("WAKE_SCREEN", JSONObject().put("unlockSwipe", true))
                    }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Ekranı Uyandır")
                    }

                    // Tableti Kilitle
                    IconButton(onClick = {
                        statusToast = "Ekran kilitlendi"
                        dispatchRemoteCommand("LOCK_SCREEN")
                    }) {
                        Icon(Icons.Default.Lock, contentDescription = "Tableti Kilitle")
                    }
                }
            }
        }
    ) { padding ->
        // CANLI EKRAN & BİRLEŞTİRİLMİŞ DOKUNMATİK KONTROL ALANI
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            val bmp = currentBitmap
            if (bmp == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        "Tablet ekran görüntüsü bekleniyor...",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            dispatchRemoteCommand("WAKE_SCREEN", JSONObject().put("unlockSwipe", true))
                            dispatchRemoteCommand("START_STREAM")
                        }
                    ) {
                        Text("Tablet Ekranını Uyandır ve Akışı Başlat")
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        // Tek bir birleşik gesture algılayıcı (TAP, LONG_PRESS ve SWIPE çakışmasını önler)
                        .pointerInput(device.deviceId) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val startPos = down.position
                                val startTime = System.currentTimeMillis()
                                var currentPos = startPos
                                lastTouchPoint = startPos

                                do {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull()
                                    if (change != null) {
                                        currentPos = change.position
                                        lastTouchPoint = currentPos
                                        change.consume()
                                    }
                                } while (event.changes.any { it.pressed })

                                val endTime = System.currentTimeMillis()
                                val elapsed = (endTime - startTime).coerceAtLeast(40L)
                                val w = size.width.coerceAtLeast(1).toFloat()
                                val h = size.height.coerceAtLeast(1).toFloat()
                                val moveDist = hypot(currentPos.x - startPos.x, currentPos.y - startPos.y)

                                if (moveDist > 24f) {
                                    // KAYDIRMA (SWIPE)
                                    val sx = (startPos.x / w).coerceIn(0.001f, 0.999f).toDouble()
                                    val sy = (startPos.y / h).coerceIn(0.001f, 0.999f).toDouble()
                                    val ex = (currentPos.x / w).coerceIn(0.001f, 0.999f).toDouble()
                                    val ey = (currentPos.y / h).coerceIn(0.001f, 0.999f).toDouble()
                                    statusToast = "Kaydırma gönderildi"
                                    dispatchRemoteCommand(
                                        "SWIPE",
                                        JSONObject()
                                            .put("startXRatio", sx)
                                            .put("startYRatio", sy)
                                            .put("endXRatio", ex)
                                            .put("endYRatio", ey)
                                            .put("duration", elapsed.coerceIn(180L, 600L))
                                    )
                                } else {
                                    // TEK DOKUNMA (TAP) veya UZUN BASMA (LONG_PRESS)
                                    val xRatio = (startPos.x / w).coerceIn(0.001f, 0.999f).toDouble()
                                    val yRatio = (startPos.y / h).coerceIn(0.001f, 0.999f).toDouble()
                                    val tapDuration = if (elapsed >= 450L) 650L else 80L
                                    statusToast = if (elapsed >= 450L) "Uzun basma gönderildi" else "Dokunma gönderildi"
                                    dispatchRemoteCommand(
                                        "TAP",
                                        JSONObject()
                                            .put("xRatio", xRatio)
                                            .put("yRatio", yRatio)
                                            .put("duration", tapDuration)
                                    )
                                }
                            }
                        }
                ) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "Canlı Tablet Ekranı",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Dokunulan noktayı gösteren görsel geri bildirim halkası
                    val touch = lastTouchPoint
                    if (touch != null) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(
                                color = Color(0x8800E5FF),
                                radius = 34f,
                                center = touch
                            )
                            drawCircle(
                                color = Color.White,
                                radius = 34f,
                                center = touch,
                                style = Stroke(width = 4f)
                            )
                        }
                    }
                }
            }
        }
    }

    // 1. UYGULAMA BAŞLATMA PENCERESİ
    if (showAppsSheet) {
        AlertDialog(
            onDismissRequest = { showAppsSheet = false },
            title = { Text("Uygulama Başlatıcı") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Tabletteki Yüklü Uygulamalar (İstediğiniz uygulamayı uzaktan açabilirsiniz):",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    if (device.installedApps.isEmpty()) {
                        Text("Uygulama listesi henüz senkronize edilmedi.")
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                            items(device.installedApps, key = { it.packageName }) { app ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(app.label, fontWeight = FontWeight.Medium)
                                        Text(
                                            app.packageName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            dispatchRemoteCommand(
                                                "LAUNCH_APP",
                                                JSONObject().put("packageName", app.packageName)
                                            )
                                            showAppsSheet = false
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Text("Uygulamayı Aç")
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAppsSheet = false }) {
                    Text("Kapat")
                }
            }
        )
    }

    // 2. SİSTEM YÖNETİMİ (SES, PARLAKLIK VE EKRAN UYANDIRMA) PENCERESİ
    if (showSystemSheet) {
        AlertDialog(
            onDismissRequest = { showSystemSheet = false },
            title = { Text("Sistem & Donanım Kontrolü") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            dispatchRemoteCommand("WAKE_SCREEN", JSONObject().put("unlockSwipe", true))
                            showSystemSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Ekranı Uyandır & Kilit Ekranını Kaydır")
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text("Ses Seviyesi: %${volumeSlider.toInt()}", fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = volumeSlider,
                        onValueChange = { volumeSlider = it },
                        onValueChangeFinished = {
                            dispatchRemoteCommand(
                                "SET_VOLUME",
                                JSONObject().put("level", volumeSlider.toInt())
                            )
                        },
                        valueRange = 0f..100f
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text("Ekran Parlaklığı: ${brightnessSlider.toInt()} / 255", fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = brightnessSlider,
                        onValueChange = { brightnessSlider = it },
                        onValueChangeFinished = {
                            dispatchRemoteCommand(
                                "SET_BRIGHTNESS",
                                JSONObject().put("level", brightnessSlider.toInt())
                            )
                        },
                        valueRange = 10f..255f
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSystemSheet = false }) {
                    Text("Tamam")
                }
            }
        )
    }
}
