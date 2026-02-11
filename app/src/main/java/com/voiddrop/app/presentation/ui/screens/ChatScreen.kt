package com.voiddrop.app.presentation.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.core.content.FileProvider
import com.voiddrop.app.domain.model.ChatMessageType
import com.voiddrop.app.domain.model.ChatMessage
import com.voiddrop.app.domain.model.TransferStatus
import com.voiddrop.app.presentation.viewmodel.ConnectionViewModel
import com.voiddrop.app.presentation.viewmodel.TransferViewModel
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    peerId: String,
    onNavigateBack: () -> Unit,
    connectionViewModel: ConnectionViewModel = hiltViewModel(),
    transferViewModel: TransferViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val chatHistory by connectionViewModel.getChatHistory(peerId).collectAsState(initial = emptyList())
    val transfers by transferViewModel.transfers.collectAsState()
    
    var messageText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    // File Picker
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { transferViewModel.sendFiles(listOf(it), peerId) }
    }

    LaunchedEffect(chatHistory.size) {
        if (chatHistory.isNotEmpty()) {
            listState.animateScrollToItem(chatHistory.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onNavigateBack) {
                Icon(Icons.Default.ArrowBack, "Back", tint = Color.White)
            }
            Text(
                "SESSION",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp)
            )
        }
        
        // Active Transfers Indicator
        if (transfers.isNotEmpty()) {
             val activeCount = transfers.count { it.status == TransferStatus.IN_PROGRESS }
             if (activeCount > 0) {
                 transfers.forEach { transfer ->
                     if (transfer.status == TransferStatus.IN_PROGRESS) {
                         Surface(
                             color = Color.DarkGray,
                             modifier = Modifier.fillMaxWidth().padding(8.dp),
                             shape = RoundedCornerShape(8.dp)
                         ) {
                             Column(modifier = Modifier.padding(12.dp)) {
                                 Row(
                                     modifier = Modifier.fillMaxWidth(),
                                     horizontalArrangement = Arrangement.SpaceBetween,
                                     verticalAlignment = Alignment.CenterVertically
                                 ) {
                                     Text(
                                         "Transferring: ${transfer.fileName}",
                                         color = Color.White,
                                         fontSize = 12.sp,
                                         modifier = Modifier.weight(1f)
                                     )
                                     Text(
                                         "${transfer.progressPercentage.toInt()}%",
                                         color = Color.Cyan,
                                         fontWeight = FontWeight.Bold,
                                         fontSize = 12.sp
                                     )
                                 }
                                 Spacer(modifier = Modifier.height(4.dp))
                                 LinearProgressIndicator(
                                     progress = transfer.progressPercentage / 100f,
                                     modifier = Modifier.fillMaxWidth(),
                                     color = Color.Cyan,
                                     trackColor = Color.Gray
                                 )
                             }
                         }
                     }
                 }
             }
        }

        // Chat List
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Mix normal chat messages and Transfer items if needed.
            // For now, listing transfers at the bottom or intermixed is hard without unified model.
            // We just show Chat History (Text).
            items(chatHistory) { msg ->
                ChatBubble(msg, isMe = msg.senderId == "me")
            }
            
            // Show completed transfers as "File Sent/Received" bubbles?
            // Ideally ConnectionRepo should track these.
        }

        // Input Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1E1E1E))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { filePickerLauncher.launch(arrayOf("*/*")) }) {
                Icon(Icons.Default.AttachFile, "Attach", tint = Color.White)
            }
            
            OutlinedTextField(
                value = messageText,
                onValueChange = { messageText = it },
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                placeholder = { Text("Message...", color = Color.Gray) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = Color.White,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent
                ),
                shape = RoundedCornerShape(24.dp)
            )
            
            IconButton(
                onClick = {
                    if (messageText.isNotBlank()) {
                        connectionViewModel.sendChatMessage(peerId, messageText)
                        messageText = ""
                    }
                },
                enabled = messageText.isNotBlank()
            ) {
                Icon(Icons.Default.Send, "Send", tint = if (messageText.isNotBlank()) Color.White else Color.Gray)
            }
        }
    }
}

@Composable
fun ChatBubble(message: ChatMessage, isMe: Boolean) {
    val align = if (isMe) Alignment.End else Alignment.Start
    val color = if (isMe) Color.Blue else Color.DarkGray
    
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = align
    ) {
        Surface(
            color = color,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(max = 280.dp)
        ) {
            Text(
                text = message.content,
                color = Color.White,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}
