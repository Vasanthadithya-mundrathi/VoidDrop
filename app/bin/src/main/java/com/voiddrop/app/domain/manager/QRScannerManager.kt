package com.voiddrop.app.domain.manager

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import com.voiddrop.app.domain.model.ConnectionInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton
import com.voiddrop.app.data.remote.QRScanner as DataQRScanner
import com.voiddrop.app.data.remote.ScanResult as DataScanResult

/**
 * Domain layer implementation of QRScanner that coordinates with data layer.
 */
@Singleton
class QRScannerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataQRScanner: DataQRScanner
) : QRScanner {
    
    companion object {
        private const val TAG = "QRScannerManager"
    }
    
    override suspend fun generateQRCode(connectionInfo: ConnectionInfo): Result<Bitmap> {
        return dataQRScanner.generateQRCode(connectionInfo)
    }
    
    override fun startScanning(): Flow<ScanResult> {
        // Check camera permission first
        if (!isCameraPermissionGranted()) {
            return kotlinx.coroutines.flow.flowOf(ScanResult.PermissionRequired)
        }
        
        // Map data layer scan results to domain layer scan results
        return dataQRScanner.startScanning().map { dataScanResult ->
            when (dataScanResult) {
                is DataScanResult.Success -> ScanResult.Success(dataScanResult.qrData)
                is DataScanResult.Error -> ScanResult.Error(mapErrorToScanError(dataScanResult.message))
                is DataScanResult.Scanning -> ScanResult.Scanning
            }
        }
    }
    
    override fun stopScanning() {
        dataQRScanner.stopScanning()
    }
    
    override suspend fun validateQRCode(qrData: String): Result<ValidationResult> {
        return try {
            val result = dataQRScanner.validateQRCode(qrData)
            
            if (result.isSuccess) {
                val connectionInfo = result.getOrThrow()
                Result.success(ValidationResult.Valid(connectionInfo))
            } else {
                val error = result.exceptionOrNull()
                Result.success(ValidationResult.Invalid(error?.message ?: "Unknown validation error"))
            }
        } catch (e: Exception) {
            Result.success(ValidationResult.Invalid("Validation failed: ${e.message}"))
        }
    }
    
    override suspend fun isCameraAvailable(): Boolean {
        return try {
            val packageManager = context.packageManager
            packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        } catch (e: Exception) {
            false
        }
    }
    
    override suspend fun requestCameraPermission(): Result<Unit> {
        return if (isCameraPermissionGranted()) {
            Result.success(Unit)
        } else {
            Result.failure(Exception("Camera permission requires user interaction"))
        }
    }
    
    /**
     * Check if camera permission is granted.
     */
    private fun isCameraPermissionGranted(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }
    
    /**
     * Map error message to ScanError enum.
     */
    private fun mapErrorToScanError(errorMessage: String): ScanError {
        return when {
            errorMessage.contains("camera", ignoreCase = true) -> {
                if (errorMessage.contains("permission", ignoreCase = true)) {
                    ScanError.PERMISSION_DENIED
                } else if (errorMessage.contains("unavailable", ignoreCase = true)) {
                    ScanError.CAMERA_UNAVAILABLE
                } else {
                    ScanError.CAMERA_ERROR
                }
            }
            errorMessage.contains("permission", ignoreCase = true) -> ScanError.PERMISSION_DENIED
            else -> ScanError.PROCESSING_ERROR
        }
    }
}