package com.voiddrop.app.domain.manager

import android.graphics.Bitmap
import com.voiddrop.app.domain.model.ConnectionInfo
import kotlinx.coroutines.flow.Flow

/**
 * Business logic interface for QR code operations.
 * 
 * This interface defines the core business logic for generating and scanning
 * QR codes used for device pairing and connection establishment.
 */
interface QRScanner {
    
    /**
     * Generate a QR code bitmap from connection information.
     * 
     * Creates a QR code containing the necessary connection information
     * that other devices can scan to establish a connection.
     * 
     * @param connectionInfo Connection information to encode
     * @return Result containing the generated QR code bitmap or error
     */
    suspend fun generateQRCode(connectionInfo: ConnectionInfo): Result<Bitmap>
    
    /**
     * Start scanning for QR codes.
     * 
     * Initiates the camera-based QR code scanning process and returns
     * a flow of scan results.
     * 
     * @return Flow of scan results
     */
    fun startScanning(): Flow<ScanResult>
    
    /**
     * Stop QR code scanning.
     * 
     * Stops the camera and releases resources used for QR code scanning.
     */
    fun stopScanning()
    
    /**
     * Validate and parse QR code data.
     * 
     * Validates the scanned QR code data and extracts connection information
     * if the QR code is valid and properly formatted.
     * 
     * @param qrData Raw QR code data string
     * @return Result containing parsed connection info or validation error
     */
    suspend fun validateQRCode(qrData: String): Result<ValidationResult>
    
    /**
     * Check if the device camera is available for scanning.
     * 
     * @return True if camera is available, false otherwise
     */
    suspend fun isCameraAvailable(): Boolean
    
    /**
     * Request camera permissions if not already granted.
     * 
     * @return Result indicating permission grant success or failure
     */
    suspend fun requestCameraPermission(): Result<Unit>
}

/**
 * Result of QR code scanning operation.
 */
sealed class ScanResult {
    /**
     * Successfully scanned a QR code.
     */
    data class Success(val qrData: String) : ScanResult()
    
    /**
     * Error occurred during scanning.
     */
    data class Error(val error: ScanError) : ScanResult()
    
    /**
     * Currently scanning (no QR code detected yet).
     */
    object Scanning : ScanResult()
    
    /**
     * Camera permission required.
     */
    object PermissionRequired : ScanResult()
}

/**
 * Result of QR code validation.
 */
sealed class ValidationResult {
    /**
     * QR code is valid and contains connection information.
     */
    data class Valid(val connectionInfo: ConnectionInfo) : ValidationResult()
    
    /**
     * QR code is invalid or malformed.
     */
    data class Invalid(val reason: String) : ValidationResult()
}

/**
 * Types of scanning errors.
 */
enum class ScanError {
    CAMERA_UNAVAILABLE,
    PERMISSION_DENIED,
    CAMERA_ERROR,
    PROCESSING_ERROR
}