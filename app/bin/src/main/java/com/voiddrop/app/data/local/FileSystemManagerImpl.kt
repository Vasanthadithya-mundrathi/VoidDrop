package com.voiddrop.app.data.local

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.voiddrop.app.domain.model.FileInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementation of file system manager for VoidDrop application.
 * 
 * Handles file operations including reading, writing, and managing files
 * with Flow-based streaming for efficient memory usage.
 */
@Singleton
class FileSystemManagerImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : FileSystemManager {
    
    companion object {
        private const val TAG = "FileSystemManagerImpl"
        private const val VOIDDROP_DIRECTORY = "VoidDrop"
        private const val CHUNK_SIZE = 64 * 1024 // 64KB chunks for optimized WebRTC throughput
        private const val MIN_FREE_SPACE_BYTES = 100 * 1024 * 1024L // 100MB minimum free space
        
        // Supported file types for transfer
        private val SUPPORTED_MIME_TYPES = setOf(
            // Documents
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "text/plain",
            "text/csv",
            "application/rtf",
            
            // Images
            "image/jpeg",
            "image/png",
            "image/gif",
            "image/bmp",
            "image/webp",
            "image/svg+xml",
            
            // Videos
            "video/mp4",
            "video/avi",
            "video/mkv",
            "video/mov",
            "video/wmv",
            "video/webm",
            "video/3gpp",
            
            // Audio
            "audio/mp3",
            "audio/wav",
            "audio/aac",
            "audio/ogg",
            "audio/flac",
            "audio/m4a",
            
            // Archives
            "application/zip",
            "application/x-rar-compressed",
            "application/x-7z-compressed",
            "application/x-tar",
            "application/gzip",
            
            // Other common types
            "application/json",
            "application/xml",
            "text/html",
            "text/css",
            "text/javascript",
            "application/octet-stream"
        )
    }
    
    override suspend fun readFile(uri: Uri): Flow<ByteArray> = flow {
        try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                val buffer = ByteArray(CHUNK_SIZE)
                var bytesRead: Int
                
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    if (bytesRead == CHUNK_SIZE) {
                        emit(buffer.copyOf())
                    } else {
                        emit(buffer.copyOf(bytesRead))
                    }
                }
            } ?: throw IOException("Unable to open input stream for URI: $uri")
        } catch (e: Exception) {
            Log.e(TAG, "Error reading file: $uri", e)
            throw IOException("Failed to read file: ${e.message}", e)
        }
    }.flowOn(Dispatchers.IO)
    
    override suspend fun writeFile(fileName: String, data: Flow<ByteArray>): Result<Uri> = withContext(Dispatchers.IO) {
        try {
            // Create VoidDrop directory if it doesn't exist
            val voidDropDir = createVoidDropDirectory().getOrThrow()
            
            // Create the target file
            val targetFile = File(voidDropDir, fileName)
            var fileIndex = 1
            var finalFile = targetFile
            
            // Handle duplicate file names
            while (finalFile.exists()) {
                val nameWithoutExtension = fileName.substringBeforeLast(".")
                val extension = fileName.substringAfterLast(".", "")
                val newName = if (extension.isNotEmpty()) {
                    "${nameWithoutExtension}_$fileIndex.$extension"
                } else {
                    "${nameWithoutExtension}_$fileIndex"
                }
                finalFile = File(voidDropDir, newName)
                fileIndex++
            }
            
            // Write data to file
            FileOutputStream(finalFile).use { outputStream ->
                data.collect { chunk ->
                    outputStream.write(chunk)
                }
                outputStream.flush()
            }
            
            Log.d(TAG, "File written successfully: ${finalFile.absolutePath}")
            Result.success(Uri.fromFile(finalFile))
            
        } catch (e: Exception) {
            Log.e(TAG, "Error writing file: $fileName", e)
            Result.failure(IOException("Failed to write file: ${e.message}", e))
        }
    }
    
    override suspend fun getFileInfo(uri: Uri): Result<FileInfo> = withContext(Dispatchers.IO) {
        try {
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)
                    
                    val name = if (nameIndex != -1) it.getString(nameIndex) else "Unknown"
                    val size = if (sizeIndex != -1) it.getLong(sizeIndex) else 0L
                    
                    // Get MIME type
                    val mimeType = context.contentResolver.getType(uri) ?: getMimeTypeFromExtension(name)
                    
                    val fileInfo = FileInfo(
                        uri = uri,
                        name = name,
                        size = size,
                        mimeType = mimeType
                    )
                    
                    Result.success(fileInfo)
                } else {
                    Result.failure(IOException("Unable to read file information"))
                }
            } ?: Result.failure(IOException("Unable to query file information"))
            
        } catch (e: Exception) {
            Log.e(TAG, "Error getting file info for URI: $uri", e)
            Result.failure(IOException("Failed to get file info: ${e.message}", e))
        }
    }
    
    override suspend fun createVoidDropDirectory(): Result<File> = withContext(Dispatchers.IO) {
        try {
            // Use external files directory for app-specific storage
            val externalFilesDir = context.getExternalFilesDir(null)
                ?: return@withContext Result.failure(IOException("External storage not available"))
            
            val voidDropDir = File(externalFilesDir, VOIDDROP_DIRECTORY)
            
            if (!voidDropDir.exists()) {
                val created = voidDropDir.mkdirs()
                if (!created) {
                    return@withContext Result.failure(IOException("Failed to create VoidDrop directory"))
                }
                Log.d(TAG, "VoidDrop directory created: ${voidDropDir.absolutePath}")
            }
            
            // Create .nomedia file to prevent media scanner from indexing
            val noMediaFile = File(voidDropDir, ".nomedia")
            if (!noMediaFile.exists()) {
                noMediaFile.createNewFile()
            }
            
            Result.success(voidDropDir)
            
        } catch (e: Exception) {
            Log.e(TAG, "Error creating VoidDrop directory", e)
            Result.failure(IOException("Failed to create directory: ${e.message}", e))
        }
    }
    
    override fun getTransferredFiles(): Flow<List<FileInfo>> = flow {
        try {
            val voidDropDir = createVoidDropDirectory().getOrNull()
            if (voidDropDir == null || !voidDropDir.exists()) {
                emit(emptyList())
                return@flow
            }
            
            val files = voidDropDir.listFiles()?.filter { file ->
                file.isFile && !file.name.startsWith(".")
            }?.mapNotNull { file ->
                try {
                    val uri = Uri.fromFile(file)
                    val mimeType = getMimeTypeFromExtension(file.name)
                    
                    FileInfo(
                        uri = uri,
                        name = file.name,
                        size = file.length(),
                        mimeType = mimeType,
                        transferDate = file.lastModified()
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Error processing file: ${file.name}", e)
                    null
                }
            } ?: emptyList()
            
            // Sort by transfer date (most recent first)
            emit(files.sortedByDescending { it.transferDate ?: 0L })
            
        } catch (e: Exception) {
            Log.e(TAG, "Error getting transferred files", e)
            emit(emptyList())
        }
    }.flowOn(Dispatchers.IO)
    
    override suspend fun hasEnoughSpace(requiredBytes: Long): Boolean = withContext(Dispatchers.IO) {
        try {
            val externalFilesDir = context.getExternalFilesDir(null) ?: return@withContext false
            val stat = StatFs(externalFilesDir.absolutePath)
            val availableBytes = stat.availableBytes
            
            // Ensure we have the required bytes plus minimum free space buffer
            val hasSpace = availableBytes >= (requiredBytes + MIN_FREE_SPACE_BYTES)
            
            Log.d(TAG, "Storage check - Required: $requiredBytes, Available: $availableBytes, Has space: $hasSpace")
            hasSpace
            
        } catch (e: Exception) {
            Log.e(TAG, "Error checking storage space", e)
            false
        }
    }
    
    override suspend fun deleteFile(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            when (uri.scheme) {
                "file" -> {
                    val file = File(uri.path ?: return@withContext Result.failure(IOException("Invalid file path")))
                    if (file.exists() && file.delete()) {
                        Log.d(TAG, "File deleted successfully: ${file.absolutePath}")
                        Result.success(Unit)
                    } else {
                        Result.failure(IOException("Failed to delete file or file does not exist"))
                    }
                }
                "content" -> {
                    // For content URIs, try to delete using DocumentFile
                    val documentFile = DocumentFile.fromSingleUri(context, uri)
                    if (documentFile?.delete() == true) {
                        Log.d(TAG, "Content file deleted successfully: $uri")
                        Result.success(Unit)
                    } else {
                        Result.failure(IOException("Failed to delete content file"))
                    }
                }
                else -> {
                    Result.failure(IOException("Unsupported URI scheme: ${uri.scheme}"))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error deleting file: $uri", e)
            Result.failure(IOException("Failed to delete file: ${e.message}", e))
        }
    }
    
    /**
     * Get MIME type from file extension.
     */
    private fun getMimeTypeFromExtension(fileName: String): String {
        val extension = fileName.substringAfterLast(".", "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) 
            ?: "application/octet-stream"
    }
    
    /**
     * Get available storage space in bytes.
     */
    override suspend fun getAvailableSpace(): Long = withContext(Dispatchers.IO) {
        try {
            val externalFilesDir = context.getExternalFilesDir(null) ?: return@withContext 0L
            val stat = StatFs(externalFilesDir.absolutePath)
            stat.availableBytes
        } catch (e: Exception) {
            Log.e(TAG, "Error getting available space", e)
            0L
        }
    }
    
    /**
     * Get total storage space in bytes.
     */
    override suspend fun getTotalSpace(): Long = withContext(Dispatchers.IO) {
        try {
            val externalFilesDir = context.getExternalFilesDir(null) ?: return@withContext 0L
            val stat = StatFs(externalFilesDir.absolutePath)
            stat.totalBytes
        } catch (e: Exception) {
            Log.e(TAG, "Error getting total space", e)
            0L
        }
    }
    
    /**
     * Get supported file types for transfer.
     */
    override fun getSupportedFileTypes(): List<String> = SUPPORTED_MIME_TYPES.toList()
    
    /**
     * Check if file type is supported for transfer.
     */
    override fun isFileTypeSupported(mimeType: String): Boolean = SUPPORTED_MIME_TYPES.contains(mimeType)
}