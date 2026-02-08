package com.voiddrop.app.domain.model

import org.webrtc.PeerConnection

data class ConnectionStats(
    val peerId: String,
    val connectionState: PeerConnection.PeerConnectionState,
    val iceConnectionState: PeerConnection.IceConnectionState,
    val bytesReceived: Long,
    val bytesSent: Long,
    val packetsReceived: Long,
    val packetsSent: Long,
    val roundTripTime: Long,
    val availableOutgoingBitrate: Long,
    val availableIncomingBitrate: Long
)
