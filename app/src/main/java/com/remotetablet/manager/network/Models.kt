package com.remotetablet.manager.network

data class InstalledAppInfo(
    val packageName: String,
    val label: String
)

data class TabletDevice(
    val deviceId: String,
    val deviceName: String,
    val model: String,
    val batteryLevel: Int,
    val isCharging: Boolean,
    val isOnline: Boolean,
    val kioskActive: Boolean,
    val pinnedPackage: String,
    val foregroundApp: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val volumeLevel: Int,
    val brightnessLevel: Int,
    val installedApps: List<InstalledAppInfo>,
    val lastSeen: Long
)

data class RemoteCommand(
    val id: Long,
    val commandType: String,
    val payloadJson: String
)

data class WebRtcSignal(
    val id: Long,
    val senderId: String,
    val signalType: String, // "offer", "answer", "candidate", "hangup"
    val signalData: String
)
