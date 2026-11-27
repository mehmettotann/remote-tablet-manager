package com.remotetablet.manager.ui

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.remotetablet.manager.agent.KioskDeviceAdminReceiver
import com.remotetablet.manager.agent.RemoteControlAccessibilityService
import com.remotetablet.manager.agent.ScreenCaptureService
import com.remotetablet.manager.agent.SystemController
import com.remotetablet.manager.network.ApiClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabletAgentScreen(
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val deviceId = remember { SystemController.getDeviceId(context) }

    var isAccessibilityEnabled by remember { mutableStateOf(false) }
    var isDeviceAdminEnabled by remember { mutableStateOf(false) }
    var canWriteSettings by remember { mutableStateOf(false) }
    var canDrawOverlays by remember { mutableStateOf(false) }
    var isServiceRunning by remember { mutableStateOf(ScreenCaptureService.isRunning) }
    var hasScreenCapture by remember { mutableStateOf(ScreenCaptureService.hasScreenCapture) }
    var frameCount by remember { mutableIntStateOf(ScreenCaptureService.uploadedFrameCount) }

    // MediaProjection (Ekran Yakalama) İzin Başlatıcısı
    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        }
    }

    LaunchedEffect(Unit) {
        var tick = 0
        while (isActive) {
            isAccessibilityEnabled = SystemController.isAccessibilityEnabled(context)
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            isDeviceAdminEnabled = dpm.isAdminActive(KioskDeviceAdminReceiver.getComponentName(context))
            canWriteSettings = Settings.System.canWrite(context)
            canDrawOverlays = Settings.canDrawOverlays(context)
            isServiceRunning = ScreenCaptureService.isRunning
            hasScreenCapture = ScreenCaptureService.hasScreenCapture
            frameCount = ScreenCaptureService.uploadedFrameCount

            // Servis henüz başlatılmadıysa bile cihazın çevrimiçi görünmesi ve komut alması için heartbeat gönder
            if (!ScreenCaptureService.isRunning && tick % 2 == 0) {
                try {
                    val (battery, charging) = SystemController.getBatteryStatus(context)
                    val dm = context.resources.displayMetrics
                    val (cmds, _) = ApiClient.sendHeartbeat(
                        context = context,
                        deviceId = deviceId,
                        deviceName = ApiClient.getCustomDeviceName(context),
                        model = Build.MODEL,
                        batteryLevel = battery,
                        isCharging = charging,
                        kioskActive = false,
                        pinnedPackage = "",
                        foregroundApp = RemoteControlAccessibilityService.currentForegroundPackage,
                        screenWidth = dm.widthPixels,
                        screenHeight = dm.heightPixels,
                        volumeLevel = SystemController.getVolumePercentage(context),
                        brightnessLevel = SystemController.getBrightness(context),
                        installedApps = if (tick == 0) SystemController.getLaunchableApps(context) else null
                    )
                    cmds.forEach { cmd ->
                        SystemController.executeCommand(context, cmd.commandType, cmd.payloadJson)
                    }
                } catch (_: Exception) {
                }
            }
            tick++
            delay(800L)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Tablet İstemci Modu (Agent)", fontWeight = FontWeight.Bold)
                        Text(
                            text = "Cihaz Adı: ${ApiClient.getCustomDeviceName(context)} • ID: $deviceId",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Ayarlar")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Genel Bağlantı Durumu Kartı
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (hasScreenCapture)
                        Color(0xFFE8F5E9)
                    else
                        MaterialTheme.colorScheme.secondaryContainer
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (hasScreenCapture)
                                Icons.Default.CheckCircle
                            else
                                Icons.Default.Info,
                            contentDescription = null,
                            tint = if (hasScreenCapture)
                                Color(0xFF2E7D32)
                            else
                                MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (hasScreenCapture)
                                "Canlı Ekran Akışı Aktif! (Gönderilen Kare: #$frameCount)"
                            else
                                "Canlı Görüntü İçin 5. Adımdaki Ekran Paylaşımını Başlatın",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Sunucu: ${ApiClient.getServerUrl(context)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { (context as? Activity)?.moveTaskToBack(true) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Home, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Arka Plana At ve Tableti Normal Kullan")
                    }
                }
            }

            // ADIM 1: Erişilebilirlik Servisi (Dokunma ve Kaydırma Kontrolü)
            PermissionStepCard(
                stepNumber = 1,
                title = "Dokunma & Tuş Kontrolü (Erişilebilirlik)",
                description = "Ayarlar > Erişilebilirlik > Yüklü Servisler / İndirilen Uygulamalar > 'Uzaktan Tablet Dokunma ve Kontrol Servisi'ni açın.",
                isGranted = isAccessibilityEnabled,
                buttonText = if (isAccessibilityEnabled) "✓ Aktif (Tekrar Aç)" else "1. Erişilebilirlik Ayarlarını Aç",
                onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    } catch (_: Exception) {
                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                }
            )

            // ADIM 2: Diğer Uygulamaların Üzerinde Göster (Kararan Ekranı Uyandırmak İçin Şart!)
            PermissionStepCard(
                stepNumber = 2,
                title = "Üstte Gösterme & Ekran Uyandırma İzni",
                description = "Tablet ekranı karardığında uzaktan uyandırabilmek ve uygulama başlatabilmek için 'Diğer uygulamaların üzerinde göster' iznini açın.",
                isGranted = canDrawOverlays,
                buttonText = if (canDrawOverlays) "✓ Aktif (Tekrar Aç)" else "2. Üstte Gösterme İznini Ver",
                onClick = {
                    try {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                }
            )

            // ADIM 3: Cihaz Yöneticisi (Ekran Kilitleme)
            PermissionStepCard(
                stepNumber = 3,
                title = "Ekran Kilitleme Yetkisi (Device Admin)",
                description = "Tableti uzaktan kilitlemek için gereklidir.",
                isGranted = isDeviceAdminEnabled,
                buttonText = if (isDeviceAdminEnabled) "✓ Aktif (Tekrar Aç)" else "3. Cihaz Yöneticisi Yetkisi Ver",
                onClick = {
                    try {
                        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                            putExtra(
                                DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                                KioskDeviceAdminReceiver.getComponentName(context)
                            )
                            putExtra(
                                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                "Uzaktan ekran kilitleme için etkinleştirin."
                            )
                        }
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                    }
                }
            )

            // ADIM 4: Sistem Ayarları Değiştirme (Parlaklık & Ses)
            PermissionStepCard(
                stepNumber = 4,
                title = "Parlaklık & Sistem Ayarları İzni",
                description = "Telefondan tabletin ekran parlaklığını ayarlayabilmek için gereklidir.",
                isGranted = canWriteSettings,
                buttonText = if (canWriteSettings) "✓ Aktif (Tekrar Aç)" else "4. Parlaklık İznini Ver",
                onClick = {
                    try {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                }
            )

            // ADIM 5: Canlı Ekran Paylaşımı ve Servisi Başlatma
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "5. Canlı Ekran Paylaşımı & Bağlantı Servisi",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Bu butona basıp ekran yakalama iznini onaylayın. Onayladığınız anda yukarıdaki 'Gönderilen Kare' sayacı artmaya başlayacaktır.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                projectionLauncher.launch(mpm.createScreenCaptureIntent())
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (hasScreenCapture) "Ekran Paylaşımı Aktif (Yenile)" else "5. Ekran Paylaşımını Başlat")
                        }

                        if (isServiceRunning) {
                            OutlinedButton(
                                onClick = {
                                    val stopIntent = Intent(context, ScreenCaptureService::class.java).apply {
                                        action = ScreenCaptureService.ACTION_STOP
                                    }
                                    context.startService(stopIntent)
                                }
                            ) {
                                Text("Durdur")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionStepCard(
    stepNumber: Int,
    title: String,
    description: String,
    isGranted: Boolean,
    buttonText: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "$stepNumber. $title",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isGranted) "✅ AÇIK" else "⚠️ KAPALI",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isGranted) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (isGranted) {
                OutlinedButton(
                    onClick = onClick,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(buttonText)
                }
            } else {
                Button(
                    onClick = onClick,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(buttonText)
                }
            }
        }
    }
}
