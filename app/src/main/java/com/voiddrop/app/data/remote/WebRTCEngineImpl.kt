package com.voiddrop.app.data.remote

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.voiddrop.app.domain.model.ConnectionStats
import com.voiddrop.app.domain.model.DataMessage
import com.voiddrop.app.domain.model.IceCandidateData
import com.voiddrop.app.domain.model.MessageType
import com.voiddrop.app.domain.model.SignalingMessage
import com.voiddrop.app.domain.model.SignalingType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.*
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementation of WebRTC engine for peer-to-peer file transfer.
 * 
 * This implementation handles WebRTC peer connections, data channels, and signaling
 * for the VoidDrop file transfer application. It supports multiple concurrent
 * connections and provides comprehensive error handling.
 */
@Singleton
class WebRTCEngineImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : WebRTCEngine {
    
    companion object {
        private const val TAG = "WebRTCEngineImpl"
        private val messageTypes = MessageType.values()
        private const val DATA_CHANNEL_LABEL = "voiddrop_data"
        private const val MAX_CONCURRENT_CONNECTIONS = 20
        private const val CONNECTION_TIMEOUT_MS = 30_000L // 30 seconds
        private const val ICE_GATHERING_TIMEOUT_MS = 10_000L // 10 seconds
        private const val CLEANUP_INTERVAL_MS = 60_000L // 1 minute

        val DEFAULT_ICE_SERVERS = listOf(
            // Google STUN servers (Global backup)
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun3.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun4.l.google.com:19302").createIceServer(),

            // Public STUN servers for redundancy
            PeerConnection.IceServer.builder("stun:stun.relay.metered.ca:80").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.voiparound.com:3478").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.voipstunt.com:3478").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.voxgratia.org:3478").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.services.mozilla.com").createIceServer(),

            // TURN servers (Metered — srinath.metered.live)
            PeerConnection.IceServer.builder("turn:global.relay.metered.ca:80")
                .setUsername("3836f2e938e0485da7ed4d0d")
                .setPassword("7WkbhTY5CJAzBnDO")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:global.relay.metered.ca:80?transport=tcp")
                .setUsername("3836f2e938e0485da7ed4d0d")
                .setPassword("7WkbhTY5CJAzBnDO")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:global.relay.metered.ca:443")
                .setUsername("3836f2e938e0485da7ed4d0d")
                .setPassword("7WkbhTY5CJAzBnDO")
                .createIceServer(),
            PeerConnection.IceServer.builder("turns:global.relay.metered.ca:443?transport=tcp")
                .setUsername("3836f2e938e0485da7ed4d0d")
                .setPassword("7WkbhTY5CJAzBnDO")
                .createIceServer()
        )
    }
    
    private var peerConnectionFactory: PeerConnectionFactory? = null
    private val peerConnections = ConcurrentHashMap<String, PeerConnection>()
    private val dataChannels = ConcurrentHashMap<String, DataChannel>()
    private val connectionStates = ConcurrentHashMap<String, MutableStateFlow<PeerConnection.PeerConnectionState>>()
    private val iceConnectionStates = ConcurrentHashMap<String, MutableStateFlow<PeerConnection.IceConnectionState>>()
    private val connectionTimestamps = ConcurrentHashMap<String, Long>()
    private val pendingIceCandidates = ConcurrentHashMap<String, MutableList<IceCandidate>>()
    private val bufferedAmountNotifications = ConcurrentHashMap<String, Channel<Unit>>()
    
    private val executor = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mutex = Mutex()
    private val gson = Gson()
    
    // Flow for receiving data messages
    private val _dataMessageFlow = MutableSharedFlow<DataMessage>(
        replay = 0,
        extraBufferCapacity = 100,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val dataMessageFlow = _dataMessageFlow.asSharedFlow()
    
    // Global connection state flow (for single connection scenarios)
    private val _globalConnectionState = MutableStateFlow(PeerConnection.PeerConnectionState.NEW)
    private val globalConnectionState: StateFlow<PeerConnection.PeerConnectionState> = _globalConnectionState.asStateFlow()
    
    // Connection events flow for monitoring
    private val _connectionEventFlow = MutableSharedFlow<ConnectionEvent>(
        replay = 0,
        extraBufferCapacity = 50,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val connectionEventFlow = _connectionEventFlow.asSharedFlow()
    
    private var isInitialized = false
    private var cleanupJob: kotlinx.coroutines.Job? = null
    
    init {
        initializeWebRTC()
        startPeriodicCleanup()
    }
    
    private fun initializeWebRTC() {
        try {
            val initializationOptions = PeerConnectionFactory.InitializationOptions.builder(context)
                .setEnableInternalTracer(false)
                .setFieldTrials("")
                .createInitializationOptions()
            
            PeerConnectionFactory.initialize(initializationOptions)
            
            val options = PeerConnectionFactory.Options().apply {
                disableEncryption = false
                disableNetworkMonitor = false
            }
            
            peerConnectionFactory = PeerConnectionFactory.builder()
                .setOptions(options)
                .createPeerConnectionFactory()
            
            isInitialized = true
            Log.d(TAG, "WebRTC initialized successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize WebRTC", e)
            isInitialized = false
        }
    }
    
    /**
     * Start periodic cleanup of timed-out connections.
     */
    private fun startPeriodicCleanup() {
        cleanupJob = scope.launch {
            while (isInitialized) {
                try {
                    cleanupTimedOutConnections()
                    delay(CLEANUP_INTERVAL_MS)
                } catch (e: Exception) {
                    Log.e(TAG, "Error during periodic cleanup", e)
                }
            }
        }
    }
    
    /**
     * Clean up connections that have timed out.
     */
    private suspend fun cleanupTimedOutConnections() {
        mutex.withLock {
            val currentTime = System.currentTimeMillis()
            val timedOutPeers = mutableListOf<String>()
            
            connectionTimestamps.forEach { (peerId, timestamp) ->
                if (currentTime - timestamp > CONNECTION_TIMEOUT_MS) {
                    val connectionState = connectionStates[peerId]?.value
                    if (connectionState == PeerConnection.PeerConnectionState.CONNECTING ||
                        connectionState == PeerConnection.PeerConnectionState.NEW) {
                        timedOutPeers.add(peerId)
                    }
                }
            }
            
            timedOutPeers.forEach { peerId ->
                Log.w(TAG, "Cleaning up timed-out connection for peer: $peerId")
                cleanupPeerConnection(peerId, ConnectionEvent.ConnectionTimeout(peerId))
            }
        }
    }
    
    /**
     * Clean up resources for a specific peer connection.
     */
    private suspend fun cleanupPeerConnection(peerId: String, event: ConnectionEvent? = null) {
        try {
            dataChannels[peerId]?.close()
            dataChannels.remove(peerId)
            
            peerConnections[peerId]?.close()
            peerConnections.remove(peerId)
            
            connectionStates.remove(peerId)
            iceConnectionStates.remove(peerId)
            connectionTimestamps.remove(peerId)
            pendingIceCandidates.remove(peerId)
            
            event?.let { _connectionEventFlow.tryEmit(it) }
            
            Log.d(TAG, "Cleaned up peer connection for peer: $peerId")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to cleanup peer connection for peer: $peerId", e)
        }
    }

    override suspend fun initializePeerConnection(peerId: String, config: PeerConnection.RTCConfiguration): Result<PeerConnection> {
        return try {
            mutex.withLock {
                if (!isInitialized) {
                    return Result.failure(IllegalStateException("WebRTC not initialized"))
                }
                
                if (peerConnections.size >= MAX_CONCURRENT_CONNECTIONS) {
                    return Result.failure(IllegalStateException("Maximum concurrent connections reached"))
                }
                
                val servers = if (config.iceServers.isEmpty()) DEFAULT_ICE_SERVERS else config.iceServers
                val rtcConfig = PeerConnection.RTCConfiguration(servers).apply {
                    bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
                    rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
                    tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
                    candidateNetworkPolicy = PeerConnection.CandidateNetworkPolicy.ALL
                    keyType = PeerConnection.KeyType.ECDSA
                    continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                    // In production set to ALL, but for emulators we heavily rely on RELAY/SRFLX
                    iceTransportsType = PeerConnection.IceTransportsType.ALL 
                    sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                }
                
                Log.d(TAG, "Initializing PeerConnection for $peerId with ${rtcConfig.iceServers.size} ICE servers")
                
                val observer = object : PeerConnection.Observer {
                    override fun onSignalingChange(state: PeerConnection.SignalingState?) {
                        Log.d(TAG, "Signaling state changed for peer $peerId: $state")
                        _connectionEventFlow.tryEmit(ConnectionEvent.SignalingStateChanged(peerId, state))
                        
                        if (state == PeerConnection.SignalingState.CLOSED) {
                           scope.launch { cleanupPeerConnection(peerId) }
                        }
                    }

                    override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                        Log.d(TAG, "ICE connection state changed for peer $peerId: $state")
                        state?.let {
                             _connectionEventFlow.tryEmit(ConnectionEvent.IceConnectionStateChanged(peerId, it))
                             iceConnectionStates[peerId]?.value = it
                             
                             if (it == PeerConnection.IceConnectionState.FAILED) {
                                 Log.w(TAG, "ICE connection failed for peer $peerId, attempting restart")
                                 scope.launch { restartIceConnection(peerId) }
                             }
                        }
                    }

                    override fun onConnectionChange(state: PeerConnection.PeerConnectionState?) {
                        Log.d(TAG, "Peer connection state changed for peer $peerId: $state")
                        state?.let {
                            _connectionEventFlow.tryEmit(ConnectionEvent.ConnectionStateChanged(peerId, it))
                            connectionStates[peerId]?.value = it
                        }
                    }

                    override fun onIceConnectionReceivingChange(receiving: Boolean) {
                        Log.d(TAG, "ICE receiving changed for peer $peerId: $receiving")
                        _connectionEventFlow.tryEmit(ConnectionEvent.IceReceivingChanged(peerId, receiving))
                    }

                    override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                         Log.d(TAG, "ICE gathering changed for peer $peerId: $state")
                         _connectionEventFlow.tryEmit(ConnectionEvent.IceGatheringStateChanged(peerId, state))
                    }

                    override fun onIceCandidate(candidate: IceCandidate?) {
                        candidate?.let {
                            Log.d(TAG, "ICE candidate generated for peer $peerId: ${it.sdp} (Server: ${it.serverUrl})")
                            _connectionEventFlow.tryEmit(ConnectionEvent.IceCandidateGenerated(peerId, it))
                        }
                    }

                    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {
                         candidates?.let {
                             Log.d(TAG, "ICE candidates removed for peer $peerId: ${it.size}")
                             _connectionEventFlow.tryEmit(ConnectionEvent.IceCandidatesRemoved(peerId, it.toList()))
                         }
                    }
                    
                    // Added for debugging TURN failures
                    override fun onIceCandidateError(event: IceCandidateErrorEvent?) {
                         Log.e(TAG, "ICE candidate error for peer $peerId: ${event?.errorCode} - ${event?.errorText} at ${event?.address}:${event?.port} (url: ${event?.url})")
                    }

                    override fun onAddStream(stream: MediaStream?) {
                        Log.d(TAG, "Stream added for peer $peerId: ${stream?.id}")
                    }

                    override fun onRemoveStream(stream: MediaStream?) {
                        Log.d(TAG, "Stream removed for peer $peerId: ${stream?.id}")
                    }

                    override fun onDataChannel(channel: DataChannel?) {
                        Log.d(TAG, "Data channel received for peer $peerId: ${channel?.label()}")
                        channel?.let {
                            setupDataChannelObserver(it, peerId)
                            dataChannels[peerId] = it
                            _connectionEventFlow.tryEmit(ConnectionEvent.DataChannelReceived(peerId, it))
                        }
                    }

                    override fun onRenegotiationNeeded() {
                        Log.d(TAG, "Renegotiation needed for peer $peerId")
                        _connectionEventFlow.tryEmit(ConnectionEvent.RenegotiationNeeded(peerId))
                        // Handle renegotiation logic if needed (e.g., creating new offer)
                    }
                } // End Observer
                val peerConnection = peerConnectionFactory?.createPeerConnection(rtcConfig, observer)
                    ?: return Result.failure(IllegalStateException("Failed to create peer connection"))
                
                peerConnections[peerId] = peerConnection
                connectionStates[peerId] = MutableStateFlow(PeerConnection.PeerConnectionState.NEW)
                iceConnectionStates[peerId] = MutableStateFlow(PeerConnection.IceConnectionState.NEW)
                connectionTimestamps[peerId] = System.currentTimeMillis()
                pendingIceCandidates[peerId] = mutableListOf()
                
                // Start connection timeout monitoring
                scope.launch {
                    monitorConnectionTimeout(peerId)
                }
                
                _connectionEventFlow.tryEmit(ConnectionEvent.ConnectionInitialized(peerId))
                
                Log.d(TAG, "Peer connection initialized for peer: $peerId")
                Result.success(peerConnection)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize peer connection", e)
            Result.failure(e)
        }
    }
    
    /**
     * Monitor connection timeout for a specific peer.
     */
    /**
     * Monitor connection timeout for a specific peer.
     */
    private suspend fun monitorConnectionTimeout(peerId: String) {
        try {
            withTimeoutOrNull(CONNECTION_TIMEOUT_MS) {
                val connectionStateFlow = connectionStates[peerId] ?: return@withTimeoutOrNull
                
                // Collect until we reach a terminal state (CONNECTED, FAILED)
                connectionStateFlow.collect { state ->
                    if (state == PeerConnection.PeerConnectionState.CONNECTED) {
                        throw java.util.concurrent.CancellationException("Connected")
                    }
                    if (state == PeerConnection.PeerConnectionState.FAILED) {
                         throw java.util.concurrent.CancellationException("Failed")
                    }
                }
            }
        } catch (e: java.util.concurrent.CancellationException) {
            if (e.message == "Connected") {
                Log.d(TAG, "Connection established within timeout for peer: $peerId")
                return
            }
        }
        
        // Timeout or Failed
        val currentState = connectionStates[peerId]?.value
        if (currentState != PeerConnection.PeerConnectionState.CONNECTED) {
             Log.w(TAG, "Connection timeout or failure for peer: $peerId (State: $currentState)")
             cleanupPeerConnection(peerId, ConnectionEvent.ConnectionTimeout(peerId))
        }
    }
    
    override suspend fun createDataChannel(channelName: String): Result<DataChannel> {
        return try {
            mutex.withLock {
                // For simplicity, use the first available peer connection
                // In a full implementation, this would be associated with a specific peer
                val peerConnection = peerConnections.values.firstOrNull()
                    ?: return Result.failure(IllegalStateException("No peer connection available"))
                
                val peerId = peerConnections.entries.first { it.value == peerConnection }.key
                
                val dataChannelInit = DataChannel.Init().apply {
                    ordered = true
                    maxRetransmits = -1
                    maxRetransmitTimeMs = -1
                    protocol = ""
                    negotiated = false
                    id = -1
                }
                
                val dataChannel = peerConnection.createDataChannel(channelName, dataChannelInit)
                    ?: return Result.failure(IllegalStateException("Failed to create data channel"))
                
                setupDataChannelObserver(dataChannel, peerId)
                dataChannels[peerId] = dataChannel
                
                Log.d(TAG, "Data channel created: $channelName for peer: $peerId")
                Result.success(dataChannel)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create data channel", e)
            Result.failure(e)
        }
    }
    
    override suspend fun handleSignaling(signal: SignalingMessage): Result<Unit> {
        return try {
            val peerConnection = peerConnections[signal.fromPeer]
                ?: return Result.failure(IllegalStateException("No peer connection found for peer: ${signal.fromPeer}"))
            
            when (signal.type) {
                SignalingType.OFFER -> {
                    // Guard: Only process OFFER if in STABLE state
                    val currentState = peerConnection.signalingState()
                    if (currentState == PeerConnection.SignalingState.STABLE) {
                        val sdp = SessionDescription(SessionDescription.Type.OFFER, signal.payload)
                        peerConnection.setRemoteDescription(createSdpObserver(signal.fromPeer, "setRemoteDescription(offer) for ${signal.fromPeer}"), sdp)
                        
                        // Creates Answer after setting Remote Description (Offer)
                        peerConnection.createAnswer(createSdpObserver(signal.fromPeer, "createAnswer for ${signal.fromPeer}"), MediaConstraints())
                        
                        // Process pending ICE candidates after setting remote description
                        scope.launch {
                            processPendingIceCandidates(signal.fromPeer)
                        }
                    } else {
                        Log.w(TAG, "Ignoring OFFER for ${signal.fromPeer} - incompatible state: $currentState")
                    }
                }
                
                SignalingType.ANSWER -> {
                    // Guard: Only process ANSWER if we are expecting one (HAVE_LOCAL_OFFER)
                    val currentState = peerConnection.signalingState()
                    if (currentState == PeerConnection.SignalingState.HAVE_LOCAL_OFFER) {
                        val sdp = SessionDescription(SessionDescription.Type.ANSWER, signal.payload)
                        peerConnection.setRemoteDescription(createSdpObserver(signal.fromPeer, "setRemoteDescription(answer) for ${signal.fromPeer}"), sdp)
                        
                        // Process pending ICE candidates after setting remote description
                        scope.launch {
                            processPendingIceCandidates(signal.fromPeer)
                        }
                    } else {
                        Log.w(TAG, "Ignoring ANSWER for ${signal.fromPeer} - incompatible state: $currentState")
                    }
                }
                
                SignalingType.ICE_CANDIDATE -> {
                    try {
                        val iceData = gson.fromJson(signal.payload, IceCandidateData::class.java)
                        val candidate = IceCandidate(iceData.sdpMid, iceData.sdpMLineIndex, iceData.sdp)
                        
                        // Check if remote description is set
                        if (peerConnection.remoteDescription == null) {
                            pendingIceCandidates[signal.fromPeer]?.add(candidate)
                            Log.d(TAG, "ICE candidate queued for peer: ${signal.fromPeer}")
                        } else {
                            val success = peerConnection.addIceCandidate(candidate)
                            if (success) {
                                _connectionEventFlow.tryEmit(ConnectionEvent.IceCandidateAdded(signal.fromPeer, candidate))
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to parse ICE candidate JSON", e)
                        // Fallback to old format if needed
                        val parts = signal.payload.split("|")
                        if (parts.size == 3) {
                            val candidate = IceCandidate(parts[0], parts[1].toInt(), parts[2])
                            if (peerConnection.remoteDescription == null) {
                                pendingIceCandidates[signal.fromPeer]?.add(candidate)
                            } else {
                                peerConnection.addIceCandidate(candidate)
                            }
                        }
                    }
                }
                
                SignalingType.PAIRING_REQUEST -> {
                    // Handle pairing request - this would typically trigger connection establishment
                    Log.d(TAG, "Received pairing request from: ${signal.fromPeer}")
                    _connectionEventFlow.tryEmit(ConnectionEvent.PairingRequestReceived(signal.fromPeer))
                }
                else -> { Log.d(TAG, "Unhandled signal type: ${signal.type}") }
            }
            
            Log.d(TAG, "Handled signaling message: ${signal.type} from ${signal.fromPeer}")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to handle signaling message", e)
            Result.failure(e)
        }
    }
    
    override fun getConnectionState(): Flow<PeerConnection.PeerConnectionState> {
        return globalConnectionState
    }
    
    override suspend fun sendData(data: ByteArray, peerId: String, type: MessageType): Result<Unit> {
        return try {
            val dataChannel = dataChannels[peerId]
                ?: return Result.failure(IllegalStateException("No data channel found for peer: $peerId"))
            
            if (dataChannel.state() != DataChannel.State.OPEN) {
                return Result.failure(IllegalStateException("Data channel not open for peer: $peerId"))
            }

            // Implement Backpressure: Wait if buffer is too full (> 1MB)
            waitWhileBufferFull(peerId, dataChannel)
            
            // Protocol: [TypeByte][Payload]
            val buffer = ByteBuffer.allocate(1 + data.size)
            buffer.put(type.ordinal.toByte())
            buffer.put(data)
            buffer.flip()
            
            val rtcBuffer = DataChannel.Buffer(buffer, true) // Binary
            val success = dataChannel.send(rtcBuffer)
            
            if (success) {
                Log.d(TAG, "Data sent successfully to peer: $peerId, type: $type, size: ${data.size} bytes")
                Result.success(Unit)
            } else {
                Result.failure(RuntimeException("Failed to send data to peer: $peerId"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send data to peer: $peerId", e)
            Result.failure(e)
        }
    }

    private suspend fun waitWhileBufferFull(peerId: String, dataChannel: DataChannel) {
        val bufferThreshold = 1024 * 1024L // 1MB
        while (dataChannel.bufferedAmount() > bufferThreshold) {
            val currentAmount = dataChannel.bufferedAmount()
            Log.d(TAG, "Backpressure: Buffer full for $peerId ($currentAmount bytes), waiting...")
            val notification = bufferedAmountNotifications.getOrPut(peerId) { Channel(Channel.CONFLATED) }
            
            // Wait for a notification that the buffer has changed
            withTimeoutOrNull(1000) { // Reduced timeout for more frequent re-checks
                notification.receive()
            }
            
            if (dataChannel.state() != DataChannel.State.OPEN) break
        }
    }
    
    override fun receiveData(): Flow<DataMessage> {
        return dataMessageFlow
    }
    
    override suspend fun getConnectionStats(peerId: String): Result<ConnectionStats> {
        return try {
            val peerConnection = peerConnections[peerId]
                ?: return Result.failure(IllegalStateException("No peer connection found for peer: $peerId"))
            
            // Note: Getting actual WebRTC stats requires RTCStatsCollector which is more complex
            // For MVP, we'll return basic connection state information
            val connectionState = connectionStates[peerId]?.value ?: PeerConnection.PeerConnectionState.NEW
            val iceConnectionState = peerConnection.iceConnectionState()
            
            val stats = ConnectionStats(
                peerId = peerId,
                connectionState = connectionState,
                iceConnectionState = iceConnectionState,
                bytesReceived = 0L, // Would need RTCStatsCollector for actual values
                bytesSent = 0L,
                packetsReceived = 0L,
                packetsSent = 0L,
                roundTripTime = 0L,
                availableOutgoingBitrate = 0L,
                availableIncomingBitrate = 0L
            )
            
            Result.success(stats)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get connection stats for peer: $peerId", e)
            Result.failure(e)
        }
    }
    
    override suspend fun addIceCandidate(candidate: String, peerId: String): Result<Unit> {
        return try {
            val peerConnection = peerConnections[peerId]
                ?: return Result.failure(IllegalStateException("No peer connection found for peer: $peerId"))
            
            val parts = candidate.split("|")
            if (parts.size == 3) {
                val iceCandidate = IceCandidate(parts[0], parts[1].toInt(), parts[2])
                
                // Check if remote description is set, if not, queue the candidate
                if (peerConnection.remoteDescription == null) {
                    pendingIceCandidates[peerId]?.add(iceCandidate)
                    Log.d(TAG, "ICE candidate queued for peer: $peerId (remote description not set)")
                } else {
                    val success = peerConnection.addIceCandidate(iceCandidate)
                    if (success) {
                        Log.d(TAG, "ICE candidate added for peer: $peerId")
                        _connectionEventFlow.tryEmit(ConnectionEvent.IceCandidateAdded(peerId, iceCandidate))
                    } else {
                        Log.w(TAG, "Failed to add ICE candidate for peer: $peerId")
                        return Result.failure(RuntimeException("Failed to add ICE candidate"))
                    }
                }
                
                Result.success(Unit)
            } else {
                Result.failure(IllegalArgumentException("Invalid ICE candidate format"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to add ICE candidate for peer: $peerId", e)
            Result.failure(e)
        }
    }
    
    /**
     * Process pending ICE candidates after remote description is set.
     */
    private suspend fun processPendingIceCandidates(peerId: String) {
        try {
            val peerConnection = peerConnections[peerId] ?: return
            val candidates = pendingIceCandidates[peerId] ?: return
            
            candidates.forEach { candidate ->
                val success = peerConnection.addIceCandidate(candidate)
                if (success) {
                    Log.d(TAG, "Pending ICE candidate added for peer: $peerId")
                    _connectionEventFlow.tryEmit(ConnectionEvent.IceCandidateAdded(peerId, candidate))
                } else {
                    Log.w(TAG, "Failed to add pending ICE candidate for peer: $peerId")
                }
            }
            
            candidates.clear()
            Log.d(TAG, "Processed ${candidates.size} pending ICE candidates for peer: $peerId")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to process pending ICE candidates for peer: $peerId", e)
        }
    }
    
    override suspend fun closePeerConnection(peerId: String) {
        try {
            mutex.withLock {
                cleanupPeerConnection(peerId, ConnectionEvent.ConnectionClosed(peerId))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to close peer connection for peer: $peerId", e)
        }
    }
    
    override suspend fun closeAllConnections() {
        try {
            mutex.withLock {
                cleanupJob?.cancel()
                
                dataChannels.values.forEach { it.close() }
                dataChannels.clear()
                
                peerConnections.values.forEach { it.close() }
                peerConnections.clear()
                
                connectionStates.clear()
                iceConnectionStates.clear()
                connectionTimestamps.clear()
                pendingIceCandidates.clear()
                
                peerConnectionFactory?.dispose()
                peerConnectionFactory = null
                
                executor.shutdown()
                isInitialized = false
                
                _connectionEventFlow.tryEmit(ConnectionEvent.AllConnectionsClosed)
                
                Log.d(TAG, "All peer connections closed and resources cleaned up")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to close all connections", e)
        }
    }
    
    override fun getMaxConcurrentConnections(): Int {
        return MAX_CONCURRENT_CONNECTIONS
    }
    
    override suspend fun isDataChannelReady(peerId: String): Boolean {
        return dataChannels[peerId]?.state() == DataChannel.State.OPEN
    }
    
    private fun generatePeerId(): String {
        return "peer_${System.currentTimeMillis()}_${(1000..9999).random()}"
    }
    


    
    /**
     * Restart ICE connection for a peer.
     * 
     * Implements the "Polite Peer" pattern to prevent simultaneous OFFER collisions:
     * - The peer with the lexicographically SMALLER ID is "impolite" and initiates the restart.
     * - The peer with the LARGER ID is "polite" and waits.
     */
    private suspend fun restartIceConnection(peerId: String) {
        try {
            val peerConnection = peerConnections[peerId] ?: return
            
            // Get our own peer ID. We compare it with the remote peerId.
            // The peer with the smaller ID is the "impolite" peer and initiates.
            val myPeerId = getMyRuntimePeerId()
            val amITheImpolitePeer = myPeerId < peerId
            
            if (!amITheImpolitePeer) {
                Log.d(TAG, "I am the POLITE peer. Waiting for remote ICE restart from $peerId.")
                return // Do not initiate, wait for remote
            }
            
            Log.d(TAG, "I am the IMPOLITE peer. Initiating ICE restart for $peerId.")
            
            // Create new ICE restart offer
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
            }
            
            peerConnection.createOffer(createSdpObserver(peerId, "ICE restart offer for $peerId"), constraints)
            Log.d(TAG, "ICE restart initiated for peer: $peerId")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to restart ICE connection for peer: $peerId", e)
        }
    }
    
    // Placeholder for getting the runtime peer ID. This will be set by the Repository.
    private var _runtimePeerId: String = "default_" + System.currentTimeMillis()
    
    override fun setMyRuntimePeerId(peerId: String) {
        _runtimePeerId = peerId
        Log.d(TAG, "Runtime Peer ID set to: $peerId")
    }
    
    fun getMyRuntimePeerId(): String = _runtimePeerId
    
    /**
     * Monitor ICE reconnection attempts.
     */
    private suspend fun monitorIceReconnection(peerId: String) {
        val startTime = System.currentTimeMillis()
        val maxWaitTime = 10_000L // 10 seconds
        
        while (System.currentTimeMillis() - startTime < maxWaitTime) {
            val iceState = iceConnectionStates[peerId]?.value
            if (iceState == PeerConnection.IceConnectionState.CONNECTED ||
                iceState == PeerConnection.IceConnectionState.COMPLETED) {
                Log.d(TAG, "ICE reconnection successful for peer: $peerId")
                return
            }
            
            if (iceState == PeerConnection.IceConnectionState.FAILED) {
                Log.w(TAG, "ICE reconnection failed for peer: $peerId")
                return
            }
            
            delay(1000) // Check every second
        }
        
        Log.w(TAG, "ICE reconnection timeout for peer: $peerId")
    }
    
    private fun setupDataChannelObserver(dataChannel: DataChannel, peerId: String) {
        dataChannel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(amount: Long) {
                val bufferThreshold = 512 * 1024L // 512KB - threshold to resume sending
                if (amount < bufferThreshold) {
                    bufferedAmountNotifications[peerId]?.trySend(Unit)
                }
            }
            
            override fun onStateChange() {
                Log.d(TAG, "Data channel state changed for peer $peerId: ${dataChannel.state()}")
            }
            
            override fun onMessage(buffer: DataChannel.Buffer?) {
                buffer?.let {
                    try {
                        val byteBuffer = it.data
                        if (byteBuffer.remaining() < 1) return@let

                        val typeOrdinal = byteBuffer.get().toInt()
                        val type = messageTypes.getOrElse(typeOrdinal) { MessageType.FILE_CHUNK }
                        
                        val data = ByteArray(byteBuffer.remaining())
                        byteBuffer.get(data)
                        
                        val dataMessage = DataMessage(
                            type = type,
                            payload = data,
                            fromPeer = peerId,
                            metadata = emptyMap()
                        )
                        
                        // Use tryEmit to preserve message ordering from the native WebRTC thread.
                        // Since dataMessageFlow is a SharedFlow with a buffer, this is safe.
                        val sendResult = _dataMessageFlow.tryEmit(dataMessage)
                        if (!sendResult) {
                            Log.e(TAG, "Failed to emit data message to flow for peer $peerId (buffer full)")
                        }
                        
                        Log.d(TAG, "Data received from peer $peerId: type=$type, ${data.size} bytes")
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to process received data from peer $peerId", e)
                    }
                }
            }
        })
    }
    
    private fun createSdpObserver(peerId: String, operation: String): SdpObserver {
        return object : SdpObserver {
            override fun onCreateSuccess(sessionDescription: SessionDescription?) {
                Log.d(TAG, "$operation - onCreateSuccess")
                val observer = this
                sessionDescription?.let { sdp ->
                    scope.launch {
                        try {
                            val peerConnection = peerConnections[peerId]
                            if (peerConnection != null) {
                                peerConnection.setLocalDescription(observer, sdp)
                                _connectionEventFlow.emit(ConnectionEvent.SdpGenerated(peerId, sdp))
                                Log.d(TAG, "Local description set and SDP generated for $peerId")
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to set local description", e)
                        }
                    }
                }
            }
            
            override fun onSetSuccess() {
                Log.d(TAG, "$operation - onSetSuccess")
            }
            
            override fun onCreateFailure(error: String?) {
                Log.e(TAG, "$operation - onCreateFailure: $error")
                _connectionEventFlow.tryEmit(ConnectionEvent.ErrorGenerated(peerId ?: "unknown", error ?: "Unknown error"))
            }
            
            override fun onSetFailure(error: String?) {
                Log.e(TAG, "$operation - onSetFailure: $error")
                _connectionEventFlow.tryEmit(ConnectionEvent.ErrorGenerated(peerId ?: "unknown", error ?: "Unknown error"))
            }
        }
    }
    
    /**
     * Get connection state for a specific peer.
     */
    fun getConnectionStateForPeer(peerId: String): Flow<PeerConnection.PeerConnectionState>? {
        return connectionStates[peerId]?.asStateFlow()
    }
    
    /**
     * Get ICE connection state for a specific peer.
     */
    fun getIceConnectionStateForPeer(peerId: String): Flow<PeerConnection.IceConnectionState>? {
        return iceConnectionStates[peerId]?.asStateFlow()
    }
    
    /**
     * Get connection events flow for monitoring.
     */
    override fun getConnectionEvents(): Flow<ConnectionEvent> = connectionEventFlow
    
    /**
     * Get all active peer IDs.
     */
    fun getActivePeerIds(): List<String> {
        return peerConnections.keys.toList()
    }
    
    /**
     * Check if a peer connection exists.
     */
    fun hasPeerConnection(peerId: String): Boolean {
        return peerConnections.containsKey(peerId)
    }

    override suspend fun connect(peerId: String): Result<Unit> {
        return try {
            mutex.withLock {
                val peerConnection = peerConnections[peerId] 
                    ?: return Result.failure(IllegalStateException("Peer connection not initialized for $peerId"))
                
                val constraints = MediaConstraints()
                peerConnection.createOffer(createSdpObserver(peerId, "createOffer for $peerId"), constraints)
                
                Log.d(TAG, "Initiated connection (Offer) for peer: $peerId")
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to connect to peer: $peerId", e)
            Result.failure(e)
        }
    }
}

/**
 * Sealed class representing various connection events.
 */
sealed class ConnectionEvent {
    data class ConnectionInitialized(val peerId: String) : ConnectionEvent()
    data class ConnectionStateChanged(val peerId: String, val state: PeerConnection.PeerConnectionState) : ConnectionEvent()
    data class IceConnectionStateChanged(val peerId: String, val state: PeerConnection.IceConnectionState) : ConnectionEvent()
    data class SignalingStateChanged(val peerId: String, val state: PeerConnection.SignalingState?) : ConnectionEvent()
    data class IceGatheringStateChanged(val peerId: String, val state: PeerConnection.IceGatheringState?) : ConnectionEvent()
    data class IceCandidateGenerated(val peerId: String, val candidate: IceCandidate) : ConnectionEvent()
    data class IceCandidateAdded(val peerId: String, val candidate: IceCandidate) : ConnectionEvent()
    data class IceCandidatesRemoved(val peerId: String, val candidates: List<IceCandidate>) : ConnectionEvent()
    data class IceReceivingChanged(val peerId: String, val receiving: Boolean) : ConnectionEvent()
    data class DataChannelReceived(val peerId: String, val dataChannel: DataChannel) : ConnectionEvent()
    data class RenegotiationNeeded(val peerId: String) : ConnectionEvent()
    data class ErrorGenerated(val peerId: String, val error: String) : ConnectionEvent()
    data class ConnectionTimeout(val peerId: String) : ConnectionEvent()
    data class ConnectionFailed(val peerId: String) : ConnectionEvent()
    data class ConnectionClosed(val peerId: String) : ConnectionEvent()
    data class PairingRequestReceived(val peerId: String) : ConnectionEvent()
    data class SdpGenerated(val peerId: String, val sessionDescription: SessionDescription) : ConnectionEvent()
    object AllConnectionsClosed : ConnectionEvent()
}