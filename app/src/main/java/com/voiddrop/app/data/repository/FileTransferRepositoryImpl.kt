package com.voiddrop.app.data.repository

import android.net.Uri
import android.util.Base64
import android.util.Log
import com.google.gson.Gson
import com.voiddrop.app.data.local.FileSystemManager
import com.voiddrop.app.data.remote.WebRTCEngine
import com.voiddrop.app.domain.manager.CryptoManager
import com.voiddrop.app.domain.model.TransferProgress
import com.voiddrop.app.domain.model.TransferRecord
import com.voiddrop.app.domain.model.TransferStatus
import com.voiddrop.app.domain.repository.FileTransferRepository
import com.voiddrop.app.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import com.voiddrop.app.domain.model.MessageType

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKey
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileTransferRepositoryImpl @Inject constructor(
    private val webRTCEngine: WebRTCEngine,
    private val fileSystemManager: FileSystemManager,
    private val cryptoManager: CryptoManager,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : FileTransferRepository {

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    
    // Internal state management

    private val sendingTransfers = ConcurrentHashMap<String, MutableStateFlow<TransferProgress>>()
    private val receivingStates = ConcurrentHashMap<String, ReceivingState>()
    private val completedTransfers = ConcurrentHashMap<String, TransferProgress>()
    private val _activeTransfers = MutableStateFlow<List<TransferProgress>>(emptyList())
    private val _transferCompletedEvent = MutableSharedFlow<TransferProgress>(extraBufferCapacity = 16)
    private var throttleJob: Job? = null
    
    private data class ReceivingState(
        val fileId: String,
        val fileName: String,
        val totalBytes: Long,
        val secretKey: SecretKey,
        val channel: SendChannel<ByteArray>,
        var receivedBytes: Long = 0,
        val startTime: Long = System.currentTimeMillis()
    )
    
    // Header sent over wire
    private data class FileHeader(
        val fileId: String,
        val name: String,
        val size: Long,
        val mimeType: String,
        val encodedKey: String
    )

    companion object {
        private const val TAG = "FileTransferRepo"
    }

    init {
        observeIncomingData()
    }

    private fun observeIncomingData() {
        scope.launch {
            webRTCEngine.receiveData().collect { message ->
                try {
                    val data = message.payload
                    val peerId = message.fromPeer

                    when (message.type) {
                        MessageType.FILE_HEADER -> handleHeader(data, peerId)
                        MessageType.FILE_CHUNK -> handleChunk(data, peerId)
                        MessageType.FILE_COMPLETE -> handleComplete(data, peerId)
                        MessageType.TRANSFER_ERROR -> handleError(data, peerId)
                        else -> { /* Ignore other types */ }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error processing incoming data", e)
                }
            }
        }
    }

    override suspend fun sendFiles(files: List<Uri>, peerId: String): Flow<TransferProgress> {
        val transferId = UUID.randomUUID().toString()
        val initialProgress = TransferProgress(
            transferId = transferId,
            fileName = "Initializing...",
            totalBytes = 0,
            transferredBytes = 0,
            status = TransferStatus.PENDING,
            peerId = peerId
        )
        
        val progressFlow = MutableStateFlow(initialProgress)
        sendingTransfers[transferId] = progressFlow
        updateActiveTransfersList()

        scope.launch(ioDispatcher) {
            try {
                files.forEach { uri ->
                    sendFile(uri, peerId, progressFlow)
                }
                
                progressFlow.value = progressFlow.value.copy(
                    status = TransferStatus.COMPLETED, 
                    fileName = "All files sent"
                )
                updateActiveTransfersList()
                
            } catch (e: Exception) {
                Log.e(TAG, "Transfer failed", e)
                val failedState = progressFlow.value.copy(
                    status = TransferStatus.FAILED, 
                    error = e.message
                )
                progressFlow.value = failedState
                updateActiveTransfersList()
                
                try {
                    webRTCEngine.sendData((e.message ?: "Unknown error").toByteArray(), peerId, MessageType.TRANSFER_ERROR)
                } catch (ignored: Exception) {}
            }
        }

        return progressFlow
    }

    private suspend fun sendFile(uri: Uri, peerId: String, progressFlow: MutableStateFlow<TransferProgress>) {
        val fileInfo = fileSystemManager.getFileInfo(uri).getOrThrow()
        val key = cryptoManager.generateKey()
        val fileId = UUID.randomUUID().toString() // New ID for specific file, but using transferId for Flow tracking
        
        progressFlow.value = progressFlow.value.copy(
            fileName = fileInfo.name,
            totalBytes = fileInfo.size,
            transferredBytes = 0,
            status = TransferStatus.IN_PROGRESS
        )
        updateActiveTransfersList() // Immediate update on start

        // 1. Send Header
        val header = FileHeader(
            fileId = fileId,
            name = fileInfo.name,
            size = fileInfo.size,
            mimeType = fileInfo.mimeType,
            encodedKey = Base64.encodeToString(cryptoManager.keyToBytes(key), Base64.NO_WRAP)
        )
        val headerJson = gson.toJson(header)
        webRTCEngine.sendData(headerJson.toByteArray(Charsets.UTF_8), peerId, MessageType.FILE_HEADER).getOrThrow()

        // 2. Stream & Send Chunks
        var bytesSent = 0L
        fileSystemManager.readFile(uri).collect { chunk ->
            val encryptedChunk = cryptoManager.encrypt(chunk, key)
            webRTCEngine.sendData(encryptedChunk, peerId, MessageType.FILE_CHUNK).getOrThrow()
            
            bytesSent += chunk.size
            val updatedProgress = progressFlow.value.copy(
                transferredBytes = bytesSent
            )
            progressFlow.value = updatedProgress
            throttleUpdateActiveTransfersList()
        }

        // 3. Send Complete
        webRTCEngine.sendData(fileId.toByteArray(Charsets.UTF_8), peerId, MessageType.FILE_COMPLETE).getOrThrow()
        
        // Finalize state and notify listeners for Chat sync
        val finalProgress = progressFlow.value.copy(
            status = TransferStatus.COMPLETED,
            transferredBytes = fileInfo.size,
            fileUri = uri.toString() // Local sender has the URI
        )
        progressFlow.value = finalProgress
        _transferCompletedEvent.tryEmit(finalProgress)
        
        updateActiveTransfersList() // Immediate update on finish
    }

    // --- Handling Incoming Data ---
    
    private suspend fun handleHeader(data: ByteArray, peerId: String) {
        try {
            val json = String(data, Charsets.UTF_8)
            val header = gson.fromJson(json, FileHeader::class.java)
            
            val keyBytes = Base64.decode(header.encodedKey, Base64.NO_WRAP)
            val secretKey = cryptoManager.bytesToKey(keyBytes)
            
            val channel = Channel<ByteArray>(Channel.UNLIMITED)
            
            scope.launch(ioDispatcher) {
                fileSystemManager.writeFile(header.name, channel.receiveAsFlow())
                    .onSuccess { uri ->
                        Log.d(TAG, "File received successfully: $uri")
                        val completedProgress = TransferProgress(
                            transferId = header.fileId,
                            fileName = header.name,
                            totalBytes = header.size,
                            transferredBytes = header.size,
                            status = TransferStatus.COMPLETED,
                            fileUri = uri.toString(),
                            peerId = peerId
                        )
                        completedTransfers[header.fileId] = completedProgress
                        _transferCompletedEvent.tryEmit(completedProgress)
                        updateActiveTransfersList()
                    }
                    .onFailure { e ->
                        Log.e(TAG, "Failed to write file", e)
                        completedTransfers[header.fileId] = TransferProgress(
                            transferId = header.fileId,
                            fileName = header.name,
                            totalBytes = header.size,
                            transferredBytes = 0,
                            status = TransferStatus.FAILED,
                            error = e.message
                        )
                        updateActiveTransfersList()
                    }
            }
            
            val state = ReceivingState(
                fileId = header.fileId,
                fileName = header.name,
                totalBytes = header.size,
                secretKey = secretKey,
                channel = channel
            )
            receivingStates[peerId] = state
            updateActiveTransfersList()

        } catch (e: Exception) {
            Log.e(TAG, "Failed to handle header", e)
        }
    }

    private suspend fun handleChunk(data: ByteArray, peerId: String) {
        val state = receivingStates[peerId] ?: return
        try {
            val decrypted = cryptoManager.decrypt(data, state.secretKey)
            state.channel.send(decrypted)
            
            state.receivedBytes += decrypted.size
            throttleUpdateActiveTransfersList()
        } catch (e: Exception) {
            Log.e(TAG, "Chunk processing failed", e)
        }
    }

    private suspend fun handleComplete(data: ByteArray, peerId: String) {
        val state = receivingStates[peerId] ?: return
        state.channel.close()
        // Wait? No, close is sufficient signal for writeFile flow to finish
        receivingStates.remove(peerId)
        updateActiveTransfersList()
        Log.d(TAG, "Transfer completed for ${state.fileName}")
    }
    
    private fun handleError(data: ByteArray, peerId: String) {
        receivingStates.remove(peerId)
        updateActiveTransfersList()
    }

    override suspend fun receiveFiles(transferId: String): Flow<TransferProgress> {
        return flowOf() // Passive UI updates via getActiveTransfers
    }

    override fun getActiveTransfers(): Flow<List<TransferProgress>> {
        return _activeTransfers.asStateFlow()
    }

    private fun updateActiveTransfersList() {
        val list = mutableListOf<TransferProgress>()
        
        sendingTransfers.values.forEach { flow ->
            list.add(flow.value)
        }
        
        receivingStates.values.forEach { state ->
            list.add(
                TransferProgress(
                    transferId = state.fileId,
                    fileName = state.fileName,
                    transferredBytes = state.receivedBytes,
                    totalBytes = state.totalBytes,
                    status = TransferStatus.IN_PROGRESS
                )
            )
        }

        completedTransfers.values.forEach { progress ->
            list.add(progress)
        }
        
        _activeTransfers.value = list
    }

    private fun throttleUpdateActiveTransfersList() {
        if (throttleJob?.isActive == true) return
        
        throttleJob = scope.launch {
            delay(200) // 5Hz UI updates
            updateActiveTransfersList()
        }
    }
    
    override fun getTransferHistory(): Flow<List<TransferRecord>> {
        return flowOf(emptyList())
    }

    override fun onTransferCompleted(): Flow<TransferProgress> = _transferCompletedEvent.asSharedFlow()
    
    override suspend fun cancelTransfer(transferId: String) {
        sendingTransfers.remove(transferId)
        updateActiveTransfersList()
    }
}