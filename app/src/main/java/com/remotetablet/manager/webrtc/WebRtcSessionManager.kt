package com.remotetablet.manager.webrtc

import android.content.Context
import com.remotetablet.manager.agent.SystemController
import com.remotetablet.manager.network.ApiClient
import com.remotetablet.manager.network.WebRtcSignal
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

/**
 * Doğrudan P2P Soket + Bulut Sinyalleşme Yöneticisi:
 * Telefon ve Tablet aynı Wi-Fi / Hotspot / VPN / LAN üzerindeyse api.php üzerinden
 * IP/Port eşleşmesi yaparak doğrudan TCP (NoDelay) P2P tüneli kurar (<10ms gecikme).
 * Farklı ağlardaysa otomatik olarak LiteSpeed HTTP/2 Keep-Alive akışını kullanır.
 */
class WebRtcSessionManager(
    private val context: Context,
    private val localId: String,
    private val onRemoteFrameReceived: ((String) -> Unit)? = null,
    private val onConnectionStateChanged: ((Boolean) -> Unit)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var activeSocket: Socket? = null
    private var socketWriter: PrintWriter? = null

    @Volatile
    var isP2PConnected: Boolean = false
        private set

    init {
        startDirectServerIfNeeded()
    }

    private fun startDirectServerIfNeeded() {
        scope.launch {
            try {
                val srv = ServerSocket(0)
                serverSocket = srv
                while (isActive && !srv.isClosed) {
                    val client = srv.accept()
                    client.tcpNoDelay = true
                    attachSocket(client)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun attachSocket(socket: Socket) {
        try {
            activeSocket?.close()
        } catch (_: Exception) {
        }
        activeSocket = socket
        socketWriter = PrintWriter(socket.getOutputStream(), true)
        isP2PConnected = true
        onConnectionStateChanged?.invoke(true)

        scope.launch {
            try {
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                while (isActive && !socket.isClosed) {
                    val line = reader.readLine() ?: break
                    if (line.startsWith("FRAME:")) {
                        onRemoteFrameReceived?.invoke(line.removePrefix("FRAME:"))
                    } else if (line.startsWith("CMD:")) {
                        val cmdJson = line.removePrefix("CMD:")
                        val obj = JSONObject(cmdJson)
                        val type = obj.optString("type")
                        val payload = obj.optJSONObject("payload")?.toString() ?: "{}"
                        SystemController.executeCommand(context, type, payload)
                    }
                }
            } catch (_: Exception) {
            } finally {
                isP2PConnected = false
                onConnectionStateChanged?.invoke(false)
            }
        }
    }

    private fun getLocalIpAddress(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                for (addr in intf.inetAddresses) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress
                    }
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    /**
     * TELEFON (Kontrolcü): Seçilen tablete P2P bağlantı isteği gönderir
     */
    fun startAsController(targetTabletId: String) {
        scope.launch {
            ApiClient.sendSignal(
                context = context,
                senderId = localId,
                receiverId = targetTabletId,
                signalType = "offer",
                signalData = JSONObject().put("request", "p2p_endpoint").toString()
            )
        }
    }

    /**
     * Gelen sinyalleri işler
     */
    fun handleIncomingSignal(signal: WebRtcSignal) {
        scope.launch {
            try {
                when (signal.signalType) {
                    "offer" -> {
                        val ip = getLocalIpAddress()
                        val port = serverSocket?.localPort ?: 0
                        if (ip != null && port > 0) {
                            val data = JSONObject()
                                .put("ip", ip)
                                .put("port", port)
                                .toString()
                            ApiClient.sendSignal(
                                context = context,
                                senderId = localId,
                                receiverId = signal.senderId,
                                signalType = "answer",
                                signalData = data
                            )
                        }
                    }

                    "answer" -> {
                        val obj = JSONObject(signal.signalData)
                        val ip = obj.optString("ip")
                        val port = obj.optInt("port", 0)
                        if (ip.isNotBlank() && port > 0) {
                            val sock = Socket()
                            sock.tcpNoDelay = true
                            sock.connect(InetSocketAddress(ip, port), 1500)
                            attachSocket(sock)
                        }
                    }

                    "hangup" -> {
                        close()
                    }
                }
            } catch (_: Exception) {
                // Farklı ağlarda ise otomatik olarak HTTP/2 bulut akışı devam eder
            }
        }
    }

    fun sendFrameOverP2P(base64Jpeg: String): Boolean {
        val writer = socketWriter ?: return false
        if (!isP2PConnected) return false
        return try {
            writer.println("FRAME:$base64Jpeg")
            !writer.checkError()
        } catch (_: Exception) {
            isP2PConnected = false
            false
        }
    }

    fun sendCommandOverP2P(commandType: String, payload: JSONObject): Boolean {
        val writer = socketWriter ?: return false
        if (!isP2PConnected) return false
        return try {
            val msg = JSONObject()
                .put("type", commandType)
                .put("payload", payload)
                .toString()
            writer.println("CMD:$msg")
            !writer.checkError()
        } catch (_: Exception) {
            isP2PConnected = false
            false
        }
    }

    fun close() {
        isP2PConnected = false
        try {
            activeSocket?.close()
            activeSocket = null
            socketWriter = null
            serverSocket?.close()
            serverSocket = null
        } catch (_: Exception) {
        }
    }
}
