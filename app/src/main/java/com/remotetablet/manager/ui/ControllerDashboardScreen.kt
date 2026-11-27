package com.remotetablet.manager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.remotetablet.manager.network.ApiClient
import com.remotetablet.manager.network.TabletDevice
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControllerDashboardScreen(
    onConnectToTablet: (TabletDevice) -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf<List<TabletDevice>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    // Otomatik cihaz listesi yenileme (her 2.5 saniyede bir)
    LaunchedEffect(Unit) {
        while (isActive) {
            devices = ApiClient.listDevices(context)
            isLoading = false
            delay(2500L)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Cihaz Yönetim Merkezi", fontWeight = FontWeight.Bold)
                        Text(
                            text = "Çevrimiçi: ${devices.count { it.isOnline }} / Toplam: ${devices.size}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            isLoading = true
                            devices = ApiClient.listDevices(context)
                            isLoading = false
                        }
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Yenile")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Sunucu Ayarları")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
        ) {
            // 1. TOPLU KOMUT PANELİ (Tüm Cihazları Tek Tuşla Yönet)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Build, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Tüm Cihazlara Toplu Komut Gönder",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    ApiClient.sendCommand(
                                        context,
                                        "ALL",
                                        "WAKE_SCREEN",
                                        JSONObject().put("unlockSwipe", true)
                                    )
                                    statusMessage = "Tüm tabletlerin ekranı uyandırıldı"
                                }
                            }
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Uyandır")
                        }

                        FilledTonalButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    ApiClient.sendCommand(context, "ALL", "LOCK_SCREEN")
                                    statusMessage = "Tüm tabletlerin ekranı kilitlendi"
                                }
                            }
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Kilitle")
                        }

                        FilledTonalButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    ApiClient.sendCommand(
                                        context,
                                        "ALL",
                                        "GLOBAL_ACTION",
                                        JSONObject().put("action", "HOME")
                                    )
                                    statusMessage = "Tüm tabletlere Ana Ekran komutu gönderildi"
                                }
                            }
                        ) {
                            Icon(Icons.Default.Home, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Ana Ekran")
                        }
                    }
                }
            }

            statusMessage?.let { msg ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (isLoading && devices.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (devices.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.outline
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Henüz kayıtlı tablet görünmüyor.", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Tabletlere uygulamayı kurup 'Tablet (İstemci)' modunda başlatın.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(devices, key = { it.deviceId }) { device ->
                        TabletDeviceCard(
                            device = device,
                            onConnect = { onConnectToTablet(device) },
                            onQuickWake = {
                                scope.launch {
                                    ApiClient.sendCommand(
                                        context,
                                        device.deviceId,
                                        "WAKE_SCREEN",
                                        JSONObject().put("unlockSwipe", true)
                                    )
                                }
                            },
                            onQuickLock = {
                                scope.launch {
                                    ApiClient.sendCommand(context, device.deviceId, "LOCK_SCREEN")
                                }
                            },
                            onQuickHome = {
                                scope.launch {
                                    ApiClient.sendCommand(
                                        context,
                                        device.deviceId,
                                        "GLOBAL_ACTION",
                                        JSONObject().put("action", "HOME")
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabletDeviceCard(
    device: TabletDevice,
    onConnect: () -> Unit,
    onQuickWake: () -> Unit,
    onQuickLock: () -> Unit,
    onQuickHome: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(if (device.isOnline) Color(0xFF2E7D32) else Color.Gray)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = device.deviceName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${device.model} • ${device.screenWidth}x${device.screenHeight}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            "Pil: %${device.batteryLevel}" + if (device.isCharging) " ⚡" else ""
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Açık Uygulama: ${device.foregroundApp.ifBlank { "Ana Ekran" }}",
                style = MaterialTheme.typography.bodySmall
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onConnect,
                    modifier = Modifier.weight(1.4f)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Canlı Bağlan")
                }

                OutlinedButton(
                    onClick = onQuickHome,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Ana Ekran")
                }

                IconButton(onClick = onQuickWake) {
                    Icon(Icons.Default.Refresh, contentDescription = "Ekranı Uyandır")
                }

                IconButton(onClick = onQuickLock) {
                    Icon(Icons.Default.Lock, contentDescription = "Ekranı Kilitle")
                }
            }
        }
    }
}
