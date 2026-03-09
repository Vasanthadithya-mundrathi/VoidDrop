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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
            channel?.subscribe()
            Log.d(TAG, "Subscribed to channel session_$sessionId")
            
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
