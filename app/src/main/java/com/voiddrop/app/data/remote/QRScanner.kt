package com.voiddrop.app.data.remote

import android.graphics.Bitmap
import com.voiddrop.app.domain.model.ConnectionInfo
import kotlinx.coroutines.flow.Flow

/**
 * Interface for QR code operations.
 */
interface QRScanner {
    
    /**
     * Generate a QR code bitmap from connection information.
     */
    suspend fun generateQRCode(connectionInfo: ConnectionInfo): Result<Bitmap>
    
    /**
     * Start scanning for QR codes.
     */
    fun startScanning(): Flow<ScanResult>
    
    /**
     * Stop QR code scanning.
     */
    fun stopScanning()
    
    /**
     * Validate and parse QR code data.
     */
    suspend fun validateQRCode(qrData: String): Result<ConnectionInfo>
}

/**
 * Result of QR code scanning operation.
 */
sealed class ScanResult {
    data class Success(val qrData: String) : ScanResult()
    data class Error(val message: String) : ScanResult()
    object Scanning : ScanResult()
}