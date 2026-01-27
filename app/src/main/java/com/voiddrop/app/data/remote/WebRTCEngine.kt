package com.voiddrop.app.data.remote

import com.voiddrop.app.domain.model.ConnectionStats
import com.voiddrop.app.domain.model.DataMessage
import com.voiddrop.app.domain.model.MessageType
import com.voiddrop.app.domain.model.SignalingMessage
import kotlinx.coroutines.flow.Flow
import org.webrtc.DataChannel
import org.webrtc.PeerConnection

/**
 * Data layer interface for WebRTC engine operations.
 * 
 * This interface defines the data layer contract for WebRTC operations,
 * matching the domain layer interface for consistency.
 */
interface WebRTCEngine {
    
    /**
     * Initialize a peer connection with the given configuration.
     */
    suspend fun initializePeerConnection(peerId: String, config: PeerConnection.RTCConfiguration): Result<PeerConnection>
    
    /**
     * Create a data channel for file transfer.
     */
    suspend fun createDataChannel(channelName: String): Result<DataChannel>
    
    /**
     * Handle incoming signaling messages.
     */
    suspend fun handleSignaling(signal: SignalingMessage): Result<Unit>
    
    /**
     * Get the current connection state.
     */
    fun getConnectionState(): Flow<PeerConnection.PeerConnectionState>
    
    /**
     * Send data to a connected peer.
     */
    suspend fun sendData(data: ByteArray, peerId: String, type: MessageType = MessageType.FILE_CHUNK): Result<Unit>
    
    /**
     * Receive data from connected peers.
     */
    fun receiveData(): Flow<DataMessage>
    
    /**
     * Get ICE connection statistics.
     */
    suspend fun getConnectionStats(peerId: String): Result<ConnectionStats>
    
    /**
     * Handle ICE candidate for connection resilience.
     */
    suspend fun addIceCandidate(candidate: String, peerId: String): Result<Unit>
    
    /**
     * Close peer connection and cleanup resources.
     */
    suspend fun closePeerConnection(peerId: String)
    
    /**
     * Close all peer connections and cleanup all resources.
     */
    suspend fun closeAllConnections()
    
    /**
     * Get maximum supported concurrent connections.
     */
    fun getMaxConcurrentConnections(): Int
    
    /**
     * Check if data channel is ready for transmission.
     */
    suspend fun isDataChannelReady(peerId: String): Boolean

    /**
     * Get flow of connection events.
     */
    fun getConnectionEvents(): Flow<ConnectionEvent>

    /**
     * Initiate connection to a peer (Create Offer).
     */
    suspend fun connect(peerId: String): Result<Unit>
    
    /**
     * Set the runtime peer ID for polite peer collision resolution.
     */
    fun setMyRuntimePeerId(peerId: String)
}