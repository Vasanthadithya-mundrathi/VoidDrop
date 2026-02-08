package com.voiddrop.app.presentation.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voiddrop.app.domain.model.TransferProgress
import com.voiddrop.app.domain.repository.FileTransferRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import android.view.View
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import java.io.File

@HiltViewModel
class TransferViewModel @Inject constructor(
    private val repository: FileTransferRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _transfers = MutableStateFlow<List<TransferProgress>>(emptyList())
    val transfers: StateFlow<List<TransferProgress>> = _transfers.asStateFlow()

    init {
        viewModelScope.launch {
            repository.getActiveTransfers().collect { list ->
                _transfers.value = list
            }
        }
    }

    fun sendFiles(uris: List<Uri>, peerId: String = "peer_id") { // In real app, pass actual peerId
        viewModelScope.launch {
            // For now, prompt asking peer? Or broadcast to all active?
            // Repository handles logic.
            repository.sendFiles(uris, peerId)
        }
    }
    
    fun cancelTransfer(id: String) {
        viewModelScope.launch {
            repository.cancelTransfer(id)
        }
    }

    fun openFile(fileUri: String) {
        try {
            val uri = Uri.parse(fileUri)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            // Handle error, maybe show a toast or update UI state
        }
    }
}
