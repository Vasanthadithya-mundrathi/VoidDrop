package com.voiddrop.app.data.remote

import android.util.Log
import com.voiddrop.app.domain.model.SignalingMessage
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.realtime.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SupabaseSignalingManager @Inject constructor(
    private val supabase: SupabaseClient
) {
    private var channel: RealtimeChannel? = null
    private val TAG = "SupabaseSignaling"
    
    // Persistent flow for signals
    private val _incomingSignals = kotlinx.coroutines.flow.MutableSharedFlow<SignalingMessage>(replay = 0, extraBufferCapacity = 64)
    
    private val _status = MutableStateFlow(RealtimeChannel.Status.UNSUBSCRIBED)
    val status: StateFlow<RealtimeChannel.Status> = _status.asStateFlow()

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
    private var connectionJob: kotlinx.coroutines.Job? = null

    // For filtering self-sent signals
    private var myPeerId: String = ""

    suspend fun connectToSession(sessionId: String, peerId: String = "") {
        if (channel != null) disconnect()
        myPeerId = peerId
        
        try {
            Log.d(TAG, "Connecting to session: $sessionId as peer: $peerId")
            channel = supabase.realtime.channel("session_$sessionId")
            
            // Observe status
            scope.launch {
                channel?.status?.collect { _status.value = it }
            }

            channel?.subscribe()
            Log.d(TAG, "Subscription requested for channel session_$sessionId")
            
            // Wait for subscription to be active (with 20s timeout for realtime connection)
            val subscribed = withTimeoutOrNull(20000) {
                channel?.status?.first { it == RealtimeChannel.Status.SUBSCRIBED }
            }
            
            if (subscribed == null) {
                Log.w(TAG, "Supabase subscription timeout after 20s, but continuing anyway")
            } else {
                Log.d(TAG, "Successfully subscribed to channel")
            }
            
            if (channel?.status?.value != RealtimeChannel.Status.SUBSCRIBED) {
                Log.w(TAG, "Connection timeout: Channel status is ${channel?.status?.value}")
            } else {
                Log.d(TAG, "Subscribed successfully to channel session_$sessionId")
            }

            // Start collecting signals for this channel
            connectionJob?.cancel()
            connectionJob = scope.launch {
                try {
                    channel?.broadcastFlow<SignalingMessage>("signal")?.collect { msg ->
                        // CRITICAL: Filter out self-sent signals
                        if (msg.fromPeer == myPeerId) {
                            Log.v(TAG, "Ignoring self-sent signal: ${msg.type}")
                            return@collect
                        }
                        
                        Log.d(TAG, "Received signal: ${msg.type} from ${msg.fromPeer}")
                        _incomingSignals.emit(msg)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error collecting signals", e)
                }
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to connect to session", e)
            throw e
        }
    }

    suspend fun sendSignal(message: SignalingMessage) {
        try {
            channel?.broadcast(
                event = "signal",
                message = message
            )
            Log.d(TAG, "Signal sent: ${message.type}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send signal", e)
        }
    }

    fun observeSignals(): Flow<SignalingMessage> = _incomingSignals

    suspend fun disconnect() {
        try {
            connectionJob?.cancel()
            channel?.unsubscribe()
            channel = null
            Log.d(TAG, "Disconnected")
        } catch (e: Exception) {
            Log.e(TAG, "Error disconnecting", e)
        }
    }
}
