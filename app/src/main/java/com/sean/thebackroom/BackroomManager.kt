package com.sean.thebackroom

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.client.plugins.websocket.webSocket as clientWebSocket
import io.ktor.http.HttpMethod
import io.ktor.server.application.install
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets as ServerWebSockets
import io.ktor.server.websocket.webSocket as serverWebSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.util.Collections
import java.util.UUID

class BackroomManager(context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val serviceType = "_backroom._tcp."

    private val serverSessions = Collections.synchronizedMap(mutableMapOf<String, io.ktor.server.websocket.DefaultWebSocketServerSession>())
    private val client = HttpClient(CIO) {
        install(ClientWebSockets)
    }
    private var server: ApplicationEngine? = null

    var masterClockOffset: Long = 0
    var isMicPermitted: Boolean = false

    fun startHost(port: Int, onAudioReceived: (String, ByteArray) -> Unit, onGuestListChanged: (List<String>) -> Unit) {
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "Backroom_Host_${Build.MODEL}"
            serviceType = this@BackroomManager.serviceType
            setPort(port)
        }

        nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, null)

        server = embeddedServer(Netty, port = port) {
            install(ServerWebSockets)
            routing {
                serverWebSocket("/stream") {
                    val clientId = UUID.randomUUID().toString()
                    serverSessions[clientId] = this
                    onGuestListChanged(serverSessions.keys.toList())
                    try {
                        for (frame in incoming) {
                            if (frame is Frame.Binary) {
                                val data = frame.readBytes()
                                if (data.size == 8) {
                                    val guestTime = ByteBuffer.wrap(data).long
                                    val response = ByteBuffer.allocate(16).putLong(guestTime).putLong(System.nanoTime()).array()
                                    send(Frame.Binary(true, response))
                                } else {
                                    onAudioReceived(clientId, data)
                                }
                            }
                        }
                    } finally {
                        serverSessions.remove(clientId)
                        onGuestListChanged(serverSessions.keys.toList())
                    }
                }
            }
        }.start(wait = false)
    }

    fun sendRemoteCommand(clientId: String, command: String) {
        CoroutineScope(Dispatchers.IO).launch {
            serverSessions[clientId]?.send(Frame.Text(command))
        }
    }

    fun broadcastAudio(data: ByteArray) {
        CoroutineScope(Dispatchers.IO).launch {
            serverSessions.values.forEach { if (it.isActive) it.send(Frame.Binary(true, data)) }
        }
    }

    fun discoverHosts(onHostFound: (String, Int) -> Unit) {
        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    nsdManager.registerServiceInfoCallback(service, Dispatchers.Main.asExecutor(), object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                        override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                            onHostFound(serviceInfo.getHostAddress(), serviceInfo.port)
                        }
                        override fun onServiceLost() {}
                        override fun onServiceInfoCallbackUnregistered() {}
                    })
                } else {
                    @Suppress("DEPRECATION")
                    nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, error: Int) {}
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            onHostFound(serviceInfo.getHostAddress(), serviceInfo.port)
                        }
                    })
                }
            }
            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, error: Int) {}
            override fun onStopDiscoveryFailed(type: String, error: Int) {}
        }
        nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
    }

    private fun NsdServiceInfo.getHostAddress(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            hostAddresses.firstOrNull()?.hostAddress ?: ""
        } else {
            @Suppress("DEPRECATION")
            host?.hostAddress ?: ""
        }
    }

    private fun kotlinx.coroutines.MainCoroutineDispatcher.asExecutor(): java.util.concurrent.Executor {
        return java.util.concurrent.Executor { command -> CoroutineScope(this).launch { command.run() } }
    }

    fun connectToHost(ip: String, port: Int, onAudioReceived: (ByteArray) -> Unit, micStream: Flow<ByteArray>) {
        CoroutineScope(Dispatchers.IO).launch {
            client.clientWebSocket(method = HttpMethod.Get, host = ip, port = port, path = "/stream") {
                launch {
                    while (isActive) {
                        send(Frame.Binary(true, ByteBuffer.allocate(8).putLong(System.nanoTime()).array()))
                        delay(1000)
                    }
                }

                launch {
                    micStream.collect { if (isMicPermitted) send(Frame.Binary(true, it)) }
                }

                for (frame in incoming) {
                    when (frame) {
                        is Frame.Binary -> {
                            val data = frame.readBytes()
                            if (data.size == 16) {
                                val t1 = ByteBuffer.wrap(data, 0, 8).long
                                val t2 = ByteBuffer.wrap(data, 8, 8).long
                                val t4 = System.nanoTime()
                                masterClockOffset = (t2 + (t4 - t1) / 2) - t4
                            } else {
                                onAudioReceived(data)
                            }
                        }
                        is Frame.Text -> {
                            val cmd = frame.readText()
                            if (cmd == "MUTE_ON") isMicPermitted = false
                            if (cmd == "MUTE_OFF") isMicPermitted = true
                        }
                        else -> {}
                    }
                }
            }
        }
    }
}
