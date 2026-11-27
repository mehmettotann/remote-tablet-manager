package com.remotetablet.manager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.remotetablet.manager.network.ApiClient
import com.remotetablet.manager.network.TabletDevice
import com.remotetablet.manager.ui.ControllerDashboardScreen
import com.remotetablet.manager.ui.LiveRemoteSessionScreen
import com.remotetablet.manager.ui.TabletAgentScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    RemoteTabletApp()
                }
            }
        }
    }
}

@Composable
fun RemoteTabletApp() {
    val context = LocalContext.current
    var role by remember { mutableStateOf(ApiClient.getDeviceRole(context)) }
    var selectedTablet by remember { mutableStateOf<TabletDevice?>(null) }
    var showSettings by remember { mutableStateOf(role.isBlank()) }

    when {
        showSettings -> {
            SetupAndRoleScreen(
                currentRole = role,
                onSaved = { newRole ->
                    role = newRole
                    showSettings = false
                }
            )
        }

        role == "CONTROLLER" -> {
            val activeTablet = selectedTablet
            if (activeTablet != null) {
                LiveRemoteSessionScreen(
                    device = activeTablet,
                    onBack = { selectedTablet = null }
                )
            } else {
                ControllerDashboardScreen(
                    onConnectToTablet = { device -> selectedTablet = device },
                    onOpenSettings = { showSettings = true }
                )
            }
        }

        role == "TABLET" -> {
            TabletAgentScreen(
                onOpenSettings = { showSettings = true }
            )
        }

        else -> {
            SetupAndRoleScreen(
                currentRole = role,
                onSaved = { newRole ->
                    role = newRole
                    showSettings = false
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupAndRoleScreen(
    currentRole: String,
    onSaved: (String) -> Unit
) {
    val context = LocalContext.current
    var serverUrl by remember { mutableStateOf(ApiClient.getServerUrl(context)) }
    var apiSecret by remember { mutableStateOf(ApiClient.getApiSecret(context)) }
    var deviceName by remember { mutableStateOf(ApiClient.getCustomDeviceName(context)) }
    var selectedRole by remember {
        mutableStateOf(if (currentRole.isNotBlank()) currentRole else "CONTROLLER")
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sunucu & Cihaz Rolü Kurulumu", fontWeight = FontWeight.Bold) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "1. Webhost (cPanel / Plesk) API Adresi",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text("API URL (örn: https://siteniz.com/remote/api.php)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = apiSecret,
                onValueChange = { apiSecret = it },
                label = { Text("API Güvenlik Anahtarı (api.php içindeki API_SECRET)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = deviceName,
                onValueChange = { deviceName = it },
                label = { Text("Cihaz Takma Adı (örn: Salon Tablet 1, Mağaza Kiosk 2)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                "2. Bu Cihazın Rolünü Seçin",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Telefon (Yönetici) Seçeneği
                FilterChip(
                    selected = selectedRole == "CONTROLLER",
                    onClick = { selectedRole = "CONTROLLER" },
                    label = {
                        Column(modifier = Modifier.padding(vertical = 8.dp)) {
                            Text("Telefon (Yönetici)", fontWeight = FontWeight.Bold)
                            Text("Tüm tabletleri gör & yönet", style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Phone, contentDescription = null)
                    },
                    modifier = Modifier.weight(1f)
                )

                // Tablet (İstemci) Seçeneği
                FilterChip(
                    selected = selectedRole == "TABLET",
                    onClick = { selectedRole = "TABLET" },
                    label = {
                        Column(modifier = Modifier.padding(vertical = 8.dp)) {
                            Text("Tablet (İstemci)", fontWeight = FontWeight.Bold)
                            Text("Uzaktan yönetilecek cihaz", style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Build, contentDescription = null)
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    ApiClient.saveSettings(
                        context = context,
                        serverUrl = serverUrl,
                        apiSecret = apiSecret,
                        role = selectedRole,
                        deviceName = deviceName
                    )
                    onSaved(selectedRole)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Kaydet ve Başlat", fontWeight = FontWeight.Bold)
            }
        }
    }
}
