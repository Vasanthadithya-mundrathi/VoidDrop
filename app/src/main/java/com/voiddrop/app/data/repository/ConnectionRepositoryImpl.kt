package com.voiddrop.app.data.repository

import android.util.Log
import com.voiddrop.app.data.remote.ConnectionEvent
import com.voiddrop.app.data.remote.SupabaseSignalingManager
import com.voiddrop.app.data.remote.WebRTCEngine
import com.voiddrop.app.domain.model.*
import com.voiddrop.app.domain.repository.ConnectionRepository
import com.voiddrop.app.domain.repository.AppSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import io.github.jan.supabase.realtime.RealtimeChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.webrtc.PeerConnection
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import com.voiddrop.app.domain.model.MessageType as WebRTCMessageType

@Singleton
class ConnectionRepositoryImpl @Inject constructor(
    private val webRTCEngine: WebRTCEngine,
    private val signalingManager: SupabaseSignalingManager,
    private val appSettingsRepository: AppSettingsRepository
) : ConnectionRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val TAG = "ConnectionRepo"

    private val _connectionStatus = MutableStateFlow(ConnectionState.DISCONNECTED)
    private val _activePeers = MutableStateFlow<List<PeerInfo>>(emptyList())
    private val _sessions = MutableStateFlow<List<PeerInfo>>(emptyList())
    
    // Chat History: PeerId -> List<ChatMessage>
    private val _chatHistory = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
    
    // For Pairing Requests (Receiver Side)
    private val _pairingRequests = MutableStateFlow<PeerInfo?>(null)
    
    // Persistent ID for this session/device
    private val myPeerId = UUID.randomUUID().toString()

    init {
        observeWebRTCEvents()
        observeSignaling()
        observeDataMessages()
        webRTCEngine.setMyRuntimePeerId(myPeerId) // For polite peer collision resolution
        Log.d(TAG, "Initialized ConnectionRepository with Peer ID: $myPeerId")
    }

    private fun observeWebRTCEvents() {
        scope.launch {
            webRTCEngine.getConnectionEvents().collect { event ->
                try {
                    when (event) {
                        is ConnectionEvent.IceCandidateGenerated -> {
                            val payload = "${event.candidate.sdpMid}|${event.candidate.sdpMLineIndex}|${event.candidate.sdp}"
                            signalingManager.sendSignal(
                                SignalingMessage(
                                    type = SignalingType.ICE_CANDIDATE,
                                    payload = payload,
                                    fromPeer = myPeerId,
                                    toPeer = event.peerId
                                )
                            )
                        }
                        is ConnectionEvent.SdpGenerated -> {
                            val signalingType = if (event.sessionDescription.type == org.webrtc.SessionDescription.Type.OFFER) {
                                SignalingType.OFFER
                            } else {
                                SignalingType.ANSWER
                            }
                            
                            signalingManager.sendSignal(
                                SignalingMessage(
                                    type = signalingType,
                                    payload = event.sessionDescription.description,
                                    fromPeer = myPeerId,
                                    toPeer = event.peerId
                                )
                            )
                        }
                        is ConnectionEvent.ConnectionStateChanged -> {
                             Log.d(TAG, "Connection state changed for ${event.peerId}: ${event.state}")
                             if (event.state == PeerConnection.PeerConnectionState.CONNECTED) {
                                 Log.d(TAG, "CONNECTED to ${event.peerId}, updating session state")
                                 _connectionStatus.value = ConnectionState.CONNECTED
                                 updateSessionConnectionState(event.peerId, ConnectionState.CONNECTED)
                             } else if (event.state == PeerConnection.PeerConnectionState.DISCONNECTED) {
                                 _connectionStatus.value = ConnectionState.DISCONNECTED
                                 updateSessionConnectionState(event.peerId, ConnectionState.DISCONNECTED)
                             }
                        }
                        else -> {}
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error handling WebRTC event", e)
                }
            }
        }
    }

    private fun observeDataMessages() {
        scope.launch {
            webRTCEngine.receiveData().collect { message ->
                if (message.type == WebRTCMessageType.TEXT) {
                    val text = String(message.payload)
                    val chatMsg = ChatMessage(
                        id = UUID.randomUUID().toString(),
                        senderId = message.fromPeer,
                        timestamp = System.currentTimeMillis(),
                        type = ChatMessageType.TEXT,
                        content = text
                    )
                    addChatMessage(message.fromPeer, chatMsg)
                }
                // File messages handled by FileTransferRepository
            }
        }
    }

    companion object {
        private const val PENDING_PEER_ID = "pending_connection"
    }

    // ... (existing code)

    private fun observeSignaling() {
        scope.launch {
            signalingManager.observeSignals().collect { signal ->
                Log.d(TAG, "Received signal: ${signal.type} from ${signal.fromPeer}")
                try {
                    when (signal.type) {
                         SignalingType.PAIRING_REQUEST -> {
                             // Payload contains Alias
                             val alias = signal.payload.ifEmpty { "Unknown Device" }
                             val info = PeerInfo(
                                 peerId = signal.fromPeer, 
                                 deviceName = alias, // Use Alias as device name
                                 alias = alias,
                                 connectionState = ConnectionState.CONNECTING,
                                 lastSeen = System.currentTimeMillis()
                             )
                             _pairingRequests.value = info
                             
                             // Add to sessions partially
                             addOrUpdateSession(info)
                         }
                         SignalingType.PAIRING_RESPONSE -> {
                             // Receiver Accepted! Sender starts negotiation
                             
                             // Update session: Replace placeholder with real ID
                             val currentSessions = _sessions.value.toMutableList()
                             val placeholderIndex = currentSessions.indexOfFirst { it.peerId == PENDING_PEER_ID }
                             
                             // Payload represents Receiver's Alias
                             val receiverAlias = signal.payload.ifEmpty { "Pairing Partner" }

                             if (placeholderIndex != -1) {
                                 val placeholder = currentSessions[placeholderIndex]
                                 val realPeerInfo = placeholder.copy(
                                     peerId = signal.fromPeer,
                                     deviceName = receiverAlias,
                                     alias = receiverAlias,
                                     connectionState = ConnectionState.CONNECTING
                                 )
                                 currentSessions.removeAt(placeholderIndex)
                                 currentSessions.add(realPeerInfo)
                                 _sessions.value = currentSessions
                             } else {
                                 addOrUpdateSession(PeerInfo(
                                     peerId = signal.fromPeer, 
                                     deviceName = receiverAlias,
                                     alias = receiverAlias,
                                     connectionState = ConnectionState.CONNECTING,
                                     lastSeen = System.currentTimeMillis()
                                 ))
                             }
                             
                             initiateWebRTCProperties(signal.fromPeer)
                         }
                         SignalingType.OFFER, SignalingType.ANSWER, SignalingType.ICE_CANDIDATE -> {
                             webRTCEngine.handleSignaling(signal)
                         }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error handling signal", e)
                }
            }
        }
    }
    
    private fun addOrUpdateSession(info: PeerInfo) {
        val current = _sessions.value.toMutableList()
        val index = current.indexOfFirst { it.peerId == info.peerId }
        if (index != -1) {
            current[index] = info
        } else {
            current.add(info)
        }
        _sessions.value = current
        _activePeers.value = current.filter { it.connectionState == ConnectionState.CONNECTED }
    }
    
    private fun updateSessionConnectionState(peerId: String, state: ConnectionState) {
        val current = _sessions.value.toMutableList()
        val index = current.indexOfFirst { it.peerId == peerId }
        if (index != -1) {
            val updated = current[index].copy(connectionState = state)
            current[index] = updated
            _sessions.value = current
            _activePeers.value = current.filter { it.connectionState == ConnectionState.CONNECTED }
        }
    }

    private fun addChatMessage(peerId: String, msg: ChatMessage) {
        val currentHistory = _chatHistory.value.toMutableMap()
        val peerHistory = currentHistory[peerId]?.toMutableList() ?: mutableListOf()
        peerHistory.add(msg)
        currentHistory[peerId] = peerHistory
        _chatHistory.value = currentHistory
    }

    private fun initiateWebRTCProperties(peerId: String) {
        scope.launch {
            try {
                // Get TURN server IP from settings
                val turnIp = appSettingsRepository.getTurnServerIp().first()
                Log.d(TAG, "Using TURN server IP: $turnIp")
                
                // Create RTCConfiguration with ICE servers
                val iceServers = getIceServers(turnIp)
                val rtcConfig = PeerConnection.RTCConfiguration(iceServers)
                
                val pcResult = webRTCEngine.initializePeerConnection(peerId, rtcConfig)
                if (pcResult.isSuccess) {
                    webRTCEngine.createDataChannel("voiddrop")
                    webRTCEngine.connect(peerId)
                } else {
                    Log.e(TAG, "Failed to initialize peer connection: ${pcResult.exceptionOrNull()}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error initiating WebRTC properties", e)
            }
        }
    }

    private fun getDeviceName(): String {
        return "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim()
            .split(" ")
            .joinToString(" ") { it.replaceFirstChar { char -> char.uppercase() } }
    }

    override suspend fun generatePairingCode(): Result<PairingCode> {
        val code = (100000..999999).random().toString()
        
        scope.launch {
            try {
                signalingManager.connectToSession(code, myPeerId)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to connect to signaling session", e)
            }
        }
        
        // Return real ID and meaningful name
        return Result.success(PairingCode(code, ConnectionInfo(myPeerId, getDeviceName(), "sig", emptyList()), 0, ""))
    }

    override suspend fun connectToPeer(pairingCode: PairingCode, alias: String): Result<Unit> {
        return try {
            val code = pairingCode.id
            signalingManager.connectToSession(code, myPeerId)
            
            kotlinx.coroutines.delay(1000)
            
            signalingManager.sendSignal(
                SignalingMessage(
                    type = SignalingType.PAIRING_REQUEST,
                    payload = alias,
                    fromPeer = myPeerId 
                )
            )
            
            // Add pending session entry
            addOrUpdateSession(PeerInfo(
                peerId = PENDING_PEER_ID,
                deviceName = "Connecting...",
                alias = "Connecting...",
                connectionState = ConnectionState.CONNECTING,
                lastSeen = System.currentTimeMillis()
            ))
            
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    override suspend fun sendChatMessage(peerId: String, content: String): Result<Unit> {
         return try {
             webRTCEngine.sendData(content.toByteArray(), peerId, WebRTCMessageType.TEXT)
             
             // Add to own history
             val chatMsg = ChatMessage(
                 id = UUID.randomUUID().toString(),
                 senderId = "me", // Identify self for UI
                 timestamp = System.currentTimeMillis(),
                 type = ChatMessageType.TEXT,
                 content = content
             )
             addChatMessage(peerId, chatMsg)
             
             Result.success(Unit)
         } catch (e: Exception) {
             Result.failure(e)
         }
    }

    override fun getIncomingPairingRequests(): Flow<PeerInfo?> = _pairingRequests.asStateFlow()

    override fun getSignalingStatus(): Flow<RealtimeChannel.Status> = signalingManager.status

    override suspend fun acceptPairingRequest(peerId: String): Result<Unit> {
        return try {
            _pairingRequests.value = null
            // Get TURN server IP from settings
            val turnIp = appSettingsRepository.getTurnServerIp().first()
            Log.d(TAG, "Using TURN server IP for accepting pairing: $turnIp")
            // Create RTCConfiguration with ICE servers
            val iceServers = getIceServers(turnIp)
            val rtcConfig = PeerConnection.RTCConfiguration(iceServers)
            webRTCEngine.initializePeerConnection(peerId, rtcConfig)
            signalingManager.sendSignal(
                SignalingMessage(
                    type = SignalingType.PAIRING_RESPONSE,
                    payload = getDeviceName(), // Send our Alias/Name
                    fromPeer = myPeerId,
                    toPeer = peerId
                )
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    // Helper to build ICE servers list (copied from WebRTCEngineImpl)
    private fun getIceServers(turnIp: String): List<org.webrtc.PeerConnection.IceServer> {
        return listOf(
            // STUN servers (for NAT traversal discovery)
            org.webrtc.PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            org.webrtc.PeerConnection.IceServer.builder("stun:stun.relay.metered.ca:80").createIceServer(),

            // Self-hosted TURN server (PRIMARY)
            org.webrtc.PeerConnection.IceServer.builder("turn:$turnIp:3478")
                .setUsername("voiddrop")
                .setPassword("voiddrop123")
                .createIceServer(),
            org.webrtc.PeerConnection.IceServer.builder("turn:$turnIp:3478?transport=tcp")
                .setUsername("voiddrop")
                .setPassword("voiddrop123")
                .createIceServer(),

            // Metered TURN servers (FALLBACK)
            org.webrtc.PeerConnection.IceServer.builder("turn:global.relay.metered.ca:80")
                .setUsername("c274f1dde41df1c235d77e48")
                .setPassword("JGwabarIhQA7dscX")
                .createIceServer(),
            org.webrtc.PeerConnection.IceServer.builder("turn:global.relay.metered.ca:80?transport=tcp")
                .setUsername("c274f1dde41df1c235d77e48")
                .setPassword("JGwabarIhQA7dscX")
                .createIceServer(),
            org.webrtc.PeerConnection.IceServer.builder("turn:global.relay.metered.ca:443")
                .setUsername("c274f1dde41df1c235d77e48")
                .setPassword("JGwabarIhQA7dscX")
                .createIceServer(),
            org.webrtc.PeerConnection.IceServer.builder("turns:global.relay.metered.ca:443?transport=tcp")
                .setUsername("c274f1dde41df1c235d77e48")
                .setPassword("JGwabarIhQA7dscX")
                .createIceServer()
        )
    }

    override fun getConnectionStatus() = _connectionStatus.asStateFlow()
    
    override fun getActivePeers() = _activePeers.asStateFlow()
    
    override fun getSessions() = _sessions.asStateFlow()
    
    override fun getChatHistory(peerId: String): Flow<List<ChatMessage>> {
        return _chatHistory.map { it[peerId] ?: emptyList() }
    }
    
    override suspend fun disconnectFromPeer(peerId: String): Result<Unit> {
        webRTCEngine.closePeerConnection(peerId)
        signalingManager.disconnect()
        updateSessionConnectionState(peerId, ConnectionState.DISCONNECTED)
        return Result.success(Unit)
    }

    override suspend fun validateQRCode(qrData: String): Result<PairingCode> {
        // Here we parse dynamic data if we had a protocol. 
        // For now, assuming code is passed directly or simple JSON.
        // Returning a generic object but with dynamic ID if possible.
        // Actually this is usually just the code string in MVP.
        return Result.success(PairingCode(qrData, ConnectionInfo(myPeerId, getDeviceName(), "sig", emptyList()), 0, ""))
    }
}