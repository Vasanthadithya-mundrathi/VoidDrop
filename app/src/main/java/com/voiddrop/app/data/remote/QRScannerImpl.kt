package com.voiddrop.app.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.voiddrop.app.domain.model.ConnectionInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementation of QR scanner using ZXing library.
 */
@Singleton
class QRScannerImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : QRScanner {
    
    companion object {
        private const val TAG = "QRScannerImpl"
        private const val QR_CODE_SIZE = 512
        private const val VOIDDROP_PREFIX = "voiddrop://"
    }
    
    private var barcodeView: DecoratedBarcodeView? = null
    private val json = Json { ignoreUnknownKeys = true }
    
    override suspend fun generateQRCode(connectionInfo: ConnectionInfo): Result<Bitmap> {
        return try {
            // Serialize connection info to JSON
            val connectionJson = json.encodeToString(connectionInfo)
            val qrData = "$VOIDDROP_PREFIX$connectionJson"
            
            // Create QR code writer
            val writer = QRCodeWriter()
            val hints = mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            
            // Generate bit matrix
            val bitMatrix: BitMatrix = writer.encode(
                qrData,
                BarcodeFormat.QR_CODE,
                QR_CODE_SIZE,
                QR_CODE_SIZE,
                hints
            )
            
            // Convert to bitmap
            val bitmap = createBitmapFromBitMatrix(bitMatrix)
            
            Result.success(bitmap)
            
        } catch (e: WriterException) {
            Result.failure(Exception("Failed to generate QR code: ${e.message}"))
        } catch (e: Exception) {
            Result.failure(Exception("Unexpected error: ${e.message}"))
        }
    }
    
    override fun startScanning(): Flow<ScanResult> = callbackFlow {
        try {
            // Create barcode view (this would typically be set from UI)
            barcodeView = DecoratedBarcodeView(context).apply {
                val callback = object : BarcodeCallback {
                    override fun barcodeResult(result: BarcodeResult?) {
                        result?.let { barcodeResult ->
                            trySend(ScanResult.Success(barcodeResult.text))
                        }
                    }
                    
                    override fun possibleResultPoints(resultPoints: MutableList<com.google.zxing.ResultPoint>?) {
                        // Optional: Handle result points for UI feedback
                    }
                }
                
                decodeContinuous(callback)
                resume()
            }
            
            // Send initial scanning state
            trySend(ScanResult.Scanning)
            
        } catch (e: Exception) {
            trySend(ScanResult.Error("Failed to start camera: ${e.message}"))
        }
        
        awaitClose {
            stopScanning()
        }
    }
    
    override fun stopScanning() {
        barcodeView?.pause()
        barcodeView = null
    }
    
    override suspend fun validateQRCode(qrData: String): Result<ConnectionInfo> {
        return try {
            // Check if it's a VoidDrop QR code
            if (!qrData.startsWith(VOIDDROP_PREFIX)) {
                return Result.failure(Exception("Invalid QR code: Not a VoidDrop QR code"))
            }
            
            // Extract JSON data
            val jsonData = qrData.removePrefix(VOIDDROP_PREFIX)
            
            // Parse connection info
            val connectionInfo = json.decodeFromString<ConnectionInfo>(jsonData)
            
            // Validate required fields
            if (connectionInfo.deviceId.isBlank()) {
                return Result.failure(Exception("Invalid QR code: Missing device ID"))
            }
            
            if (connectionInfo.deviceName.isBlank()) {
                return Result.failure(Exception("Invalid QR code: Missing device name"))
            }
            
            if (connectionInfo.signalingData.isBlank()) {
                return Result.failure(Exception("Invalid QR code: Missing signaling data"))
            }
            
            Result.success(connectionInfo)
            
        } catch (e: Exception) {
            Result.failure(Exception("Invalid QR code format: ${e.message}"))
        }
    }
    
    /**
     * Convert BitMatrix to Bitmap.
     */
    private fun createBitmapFromBitMatrix(bitMatrix: BitMatrix): Bitmap {
        val width = bitMatrix.width
        val height = bitMatrix.height
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        
        for (x in 0 until width) {
            for (y in 0 until height) {
                bitmap.setPixel(x, y, if (bitMatrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        
        return bitmap
    }
    
    /**
     * Get the barcode view for UI integration.
     * This method should be called from the UI layer to get the camera view.
     */
    fun getBarcodeView(): DecoratedBarcodeView? = barcodeView
}