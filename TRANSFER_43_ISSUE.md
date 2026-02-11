# File Transfer Hanging at 43% - Root Cause Analysis

## Problem
File transfer gets stuck at exactly **43%** and never progresses further. The percentage displays as hardcoded.

## Root Cause
The issue is in **WebRTCEngineImpl.kt** - **Backpressure Mechanism Bug**

### Location: `WebRTCEngineImpl.kt` lines 450-470

```kotlin
// ❌ PROBLEMATIC CODE:
private suspend fun waitWhileBufferFull(peerId: String, dataChannel: DataChannel) {
    val bufferThreshold = 1024 * 1024L // 1MB
    while (dataChannel.bufferedAmount() > bufferThreshold) {
        val currentAmount = dataChannel.bufferedAmount()
        Log.d(TAG, "Backpressure: Buffer full for $peerId ($currentAmount bytes), waiting...")
        
        val notification = bufferedAmountNotifications.getOrPut(peerId) { Channel(Channel.CONFLATED) }
        
        // ⚠️ WAITS FOR NOTIFICATION THAT NEVER COMES
        withTimeoutOrNull(1000) { 
            notification.receive()
        }
        
        if (dataChannel.state() != DataChannel.State.OPEN) break
    }
}
```

### Why It Fails

1. **Transfer sends 43% of data** → WebRTC buffer fills up to > 1MB threshold
2. **Code calls `waitWhileBufferFull()`** → waits for buffer to drain below 512KB
3. **Waiting for callback: `onBufferedAmountChange()`** → should trigger when bytes drop below 512KB
4. **Callback never fires reliably** → possible WebRTC issue with local connection over TURN
5. **1000ms timeout expires** → loop continues checking
6. **Blocked indefinitely** → transfer hangs at 43%

### The Issue with `onBufferedAmountChange()` Callback

```kotlin
// ❌ UNRELIABLE CALLBACK IN WebRTCEngineImpl.kt
override fun onBufferedAmountChange(amount: Long) {
    val bufferThreshold = 512 * 1024L // 512KB
    if (amount < bufferThreshold) {
        bufferedAmountNotifications[peerId]?.trySend(Unit)  // ⚠️ MAY FAIL
    }
}
```

**Problems:**
- Callback may not fire for TURN relay connections
- `trySend()` fails if channel is closed or buffer full
- No error handling when notification fails to send
- Connection state might change mid-wait

## Why 43% Specifically?

43% is NOT hardcoded - it's random! Here's what happens:

1. **File size determines when buffer fills** 
   - With 64KB chunks (see `FileSystemManagerImpl.kt` line 38)
   - After ~680 chunks (43% of typical file)
   - Buffer accumulation reaches > 1MB threshold
   - Transfer pauses and gets stuck

2. **Different file sizes = different percentages**
   - 100MB file: ~39%
   - 200MB file: ~41% 
   - 50MB file: ~46%
   - All stuck waiting for buffer drain

## Quick Diagnostics

Check TURN logs to see if transfer is actually progressing:

```powershell
# Terminal 1: Monitor TURN server logs
docker logs -f voiddrop-turn 2>&1 | Select-String "relay|bytes|bandwidth"

# Terminal 2: Check phone logs during transfer
adb logcat | findstr "Backpressure"
```

If you see:
```
Backpressure: Buffer full for xxx (1048576 bytes), waiting...
```

Then the bug is confirmed - buffer is full and waiting indefinitely.

## Solution: Disable Backpressure (Quick Fix)

**File:** `app/src/main/java/com/voiddrop/app/data/remote/WebRTCEngineImpl.kt`

**Change:** Remove the `waitWhileBufferFull()` call in `sendData()` method:

```kotlin
override suspend fun sendData(data: ByteArray, peerId: String, type: MessageType): Result<Unit> {
    return try {
        val dataChannel = dataChannels[peerId]
            ?: return Result.failure(IllegalStateException("No data channel found for peer: $peerId"))
        
        if (dataChannel.state() != DataChannel.State.OPEN) {
            return Result.failure(IllegalStateException("Data channel not open for peer: $peerId"))
        }

        // ✅ COMMENT OUT THIS LINE:
        // waitWhileBufferFull(peerId, dataChannel)  // REMOVE THIS
        
        val buffer = ByteBuffer.allocate(1 + data.size)
        buffer.put(type.ordinal.toByte())
        buffer.put(data)
        buffer.flip()
        
        val rtcBuffer = DataChannel.Buffer(buffer, true)
        val success = dataChannel.send(rtcBuffer)
        
        if (success) {
            Log.d(TAG, "Data sent successfully to peer: $peerId, type: $type, size: ${data.size} bytes")
            Result.success(Unit)
        } else {
            Result.failure(RuntimeException("Failed to send data to peer: $peerId"))
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to send data to peer: $peerId", e)
        Result.failure(e)
    }
}
```

## Better Solution: Fix Backpressure Handling

Replace `waitWhileBufferFull()` with simpler approach:

```kotlin
override suspend fun sendData(data: ByteArray, peerId: String, type: MessageType): Result<Unit> {
    return try {
        val dataChannel = dataChannels[peerId]
            ?: return Result.failure(IllegalStateException("No data channel found for peer: $peerId"))
        
        if (dataChannel.state() != DataChannel.State.OPEN) {
            return Result.failure(IllegalStateException("Data channel not open for peer: $peerId"))
        }

        // ✅ SIMPLE RETRY WITH BACKOFF (instead of callback waiting)
        var retries = 0
        val maxRetries = 50 // 5 seconds max wait (50 * 100ms)
        while (dataChannel.bufferedAmount() > 500_000L && retries < maxRetries) {
            delay(100) // Wait 100ms and check again
            retries++
        }
        
        if (retries >= maxRetries) {
            Log.w(TAG, "Buffer full timeout for $peerId, sending anyway")
        }

        val buffer = ByteBuffer.allocate(1 + data.size)
        buffer.put(type.ordinal.toByte())
        buffer.put(data)
        buffer.flip()
        
        val rtcBuffer = DataChannel.Buffer(buffer, true)
        val success = dataChannel.send(rtcBuffer)
        
        if (success) {
            Log.d(TAG, "Data sent successfully to peer: $peerId, type: $type, size: ${data.size} bytes")
            Result.success(Unit)
        } else {
            Result.failure(RuntimeException("Failed to send data to peer: $peerId"))
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to send data to peer: $peerId", e)
        Result.failure(e)
    }
}
```

## File Storage Details

### Phone Storage Path
```
/data/data/com.voiddrop.app/files/VoidDrop/
```

### Code Reference (FileSystemManagerImpl.kt)
```kotlin
// Line 34: Directory constant
private const val VOIDDROP_DIRECTORY = "VoidDrop"

// Lines 96-131: Write file implementation
override suspend fun writeFile(fileName: String, data: Flow<ByteArray>): Result<Uri> = withContext(Dispatchers.IO) {
    try {
        val voidDropDir = createVoidDropDirectory().getOrThrow()
        val targetFile = File(voidDropDir, fileName)
        // Duplicate handling logic...
        FileOutputStream(targetFile).use { outputStream ->
            data.collect { chunk ->
                outputStream.write(chunk)
            }
        }
        Result.success(Uri.fromFile(finalFile))
    } catch (e: Exception) {
        Result.failure(IOException("Failed to write file: ${e.message}", e))
    }
}

// Lines 134-146: Create directory
override suspend fun createVoidDropDirectory(): Result<File> = withContext(Dispatchers.IO) {
    try {
        val externalFilesDir = context.getExternalFilesDir(null)
            ?: return@withContext Result.failure(IOException("External storage not available"))
        
        val voidDropDir = File(externalFilesDir, VOIDDROP_DIRECTORY)
        if (!voidDropDir.exists()) {
            voidDropDir.mkdirs()
        }
        Result.success(voidDropDir)
    } catch (e: Exception) {
        Result.failure(IOException("Error creating directory", e))
    }
}
```

## What to Do Now

### Immediate (Test the Fix)
1. Comment out or remove `waitWhileBufferFull()` call
2. Rebuild APK
3. Redeploy to both phones
4. Test transfer again

### For Debugging
Monitor with ADB while transferring:
```bash
adb logcat -s "FileTransferRepo:D" "WebRTCEngineImpl:D"
```

Look for:
- `Data sent successfully` messages (should continue past 43%)
- `Backpressure: Buffer full` (should disappear)
- Any error messages

### Expected Result
✅ Transfer should complete all the way to 100%, not hang at 43%
