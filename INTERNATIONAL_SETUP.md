# VoidDrop International Setup Guide
## Hyderabad ↔ USA P2P File Transfer

---

## ✅ COMPLETED CONFIGURATION

### 1. **TURN Server**
- **Docker Container**: `voiddrop-turn` (Running)
- **Local Address**: `localhost:3478`
- **Public Address**: `171.61.238.200:3478`
- **Credentials**: 
  - Username: `voiddrop`
  - Password: `voiddrop123`
- **Config File**: `_old_turn-server/turnserver.conf`
- **Updated**: `external-ip=171.61.238.200`

### 2. **Signaling Backend**
- **Service**: Supabase Realtime
- **Project URL**: `https://xwymefuepwxswgbcstjh.supabase.co`
- **Timeout**: 20 seconds (increased for reliability)
- **Status**: ✅ Configured and working

### 3. **App Configuration**
- **Default TURN IP**: `171.61.238.200` (public IP)
- **Default TURN Port**: `3478`
- **File**: `app/src/main/java/com/voiddrop/app/data/repository/AppSettingsRepositoryImpl.kt`
- **APK Built**: ✅ `app/build/outputs/apk/debug/app-debug.apk`

---

## 📱 DEPLOYMENT INSTRUCTIONS

### Prerequisites
- Android SDK Platform Tools (adb)
- USB cable or wireless ADB setup
- Both phones connected to any internet (NOT required to be on same network)

### Step 1: Install APK on Phone A (Hyderabad)
```powershell
# Connect phone A via USB
adb devices  # Verify phone is listed

# Install APK
adb install app/build/outputs/apk/debug/app-debug.apk

# If you get multiple devices, specify:
adb -s <DEVICE_ID> install app/build/outputs/apk/debug/app-debug.apk
```

### Step 2: Install APK on Phone B (USA)
```powershell
# Disconnect Phone A
adb disconnect

# Connect phone B via USB
adb devices  # Verify phone B is listed

# Install APK
adb install app/build/outputs/apk/debug/app-debug.apk
```

### Step 3: Deploy APK Wirelessly (Optional)
```powershell
# Once APK is installed once via USB, you can use wireless ADB:
# Phone: Settings → Developer Options → Enable "Wireless debugging"

# Connect from PC:
adb connect <PHONE_IP>:5555

# Install wirelessly:
adb install app/build/outputs/apk/debug/app-debug.apk
```

---

## 🧪 TESTING PROTOCOL

### Test 1: Local Network Connectivity
1. **Phone A & B**: Connect to same Wi-Fi network
2. **Phone A**: Open VoidDrop → Tap "Create Session"
3. **Phone B**: Scan QR code
4. **Phone B**: Connection established → Tap "Share Files"
5. **Phone A**: Accept and verify transfer progress shows "45%" (cyan color)
6. **Expected**: File transfers at ~10-50 MB/s (local network speed)

### Test 2: International Connectivity
1. **Phone A**: Move to Hyderabad network (any internet)
2. **Phone B**: Stay in USA network (any internet)
3. **Phone A**: Open VoidDrop → Tap "Create Session"
4. **Phone B**: Scan QR code from far away
5. **Phone B**: Should connect via Supabase signaling and TURN relay
6. **Expected**: File transfers will be slower (~1-5 MB/s) due to TURN relay
7. **Expected**: Cyan progress percentage visible on both screens

### Test 3: TURN Server Relay Verification
Monitor TURN server logs while transferring:
```powershell
# Terminal 1: Start continuous log monitoring
docker logs -f voiddrop-turn | Select-String "relay"

# Terminal 2: Trigger file transfer on phones
# Look for relay connection messages in logs
```

---

## 🔍 TROUBLESHOOTING

### Issue: "Connection Timeout"
**Cause**: TURN server unreachable from phone's network
**Solution**:
```powershell
# Verify TURN server is accessible
# Run from phone's network:
telnet 171.61.238.200 3478
# Should connect (or hang briefly then close)

# If fails, check:
1. Phone has working internet
2. Router/ISP not blocking port 3478
3. TURN server still running: docker ps | grep voiddrop-turn
```

### Issue: "Connection Works Locally But Not Internationally"
**Cause**: TURN server needs router port forwarding
**Solution**:
```powershell
# Check if port 3478 is accessible from outside
# From USA phone, try to telnet:
# telnet 171.61.238.200 3478

# If blocked:
# 1. Log into your router settings
# 2. Forward Port 3478 (TCP/UDP) → 192.168.1.6:3478
# 3. Restart TURN server: docker restart voiddrop-turn
```

### Issue: "File Says IN_PROGRESS But Never Completes"
**Cause**: Network interruption during transfer
**Solution**:
```powershell
# The app now checks send results, so this should not happen
# If it does:
1. Check TURN server logs: docker logs voiddrop-turn
2. Verify both phones have stable internet
3. Try smaller file first
4. Monitor TURN relay usage: docker stats voiddrop-turn
```

### Issue: "Phones Can't Find Each Other via QR Scan"
**Cause**: Supabase signaling issue
**Solution**:
```kotlin
// Check if Supabase is configured:
// Phone: Settings → Check if server shows "Configuring..."
// If so, wait 20 seconds (timeout)

// If issue persists:
// 1. Both phones must have working internet
// 2. Check Supabase status: https://status.supabase.com
// 3. Verify Supabase project is not rate-limited
```

---

## 📊 NETWORK ARCHITECTURE

```
Phone A (Hyderabad, Network 1)
    ↓ Internet
    ├→ Supabase (Signaling/Pairing) [Fast]
    └→ TURN Server (171.61.238.200:3478) for relay [Slower P2P]
       ↑ Relayed through
Phone B (USA, Network 2)
       ↑ Internet
    ├→ Supabase (Signaling/Pairing) [Fast]
    └→ TURN Server (171.61.238.200:3478) for relay [Slower P2P]

Key Points:
- Supabase: Used only for initial QR pairing (fast, ~100ms)
- TURN Relay: Used for actual file bytes (slower, ~50-100ms per packet)
- Direct P2P: Attempted first but fails due to NAT (that's why TURN exists)
```

---

## 📈 EXPECTED PERFORMANCE

| Scenario | Speed | Latency | Reliability |
|----------|-------|---------|------------|
| **Local (Same Wi-Fi)** | 10-50 MB/s | 1-5ms | ✅ Excellent |
| **International (TURN)** | 1-5 MB/s | 50-150ms | ⚠️ Good (depends on ISP) |
| **International (Direct)** | N/A | N/A | ❌ Not possible (NAT blocked) |

---

## 🛠️ MONITORING & MAINTENANCE

### Check TURN Server Health
```powershell
# Verify container is running
docker ps | grep voiddrop-turn

# Check resource usage
docker stats voiddrop-turn

# View real-time logs
docker logs -f voiddrop-turn

# Restart if needed
docker restart voiddrop-turn
```

### Monitor File Transfers
```powershell
# While transferring, check relay activity:
docker logs -f voiddrop-turn | findstr /i "relay\|allocation"
```

### Verify Public IP Accessibility
```powershell
# From any external network:
Test-NetConnection -ComputerName 171.61.238.200 -Port 3478 -InformationLevel Detailed
```

---

## 📝 CONFIGURATION FILES LOCATION

| Component | File | Location |
|-----------|------|----------|
| TURN Config | `turnserver.conf` | `_old_turn-server/turnserver.conf` |
| App Default TURN IP | `AppSettingsRepositoryImpl.kt` | `app/src/main/java/com/voiddrop/app/data/repository/` |
| Docker Compose | `docker-compose.yml` | `_old_turn-server/docker-compose.yml` |
| APK | `app-debug.apk` | `app/build/outputs/apk/debug/` |

---

## ✅ SUCCESS CRITERIA

You've successfully configured international P2P file transfer when:

1. ✅ Phone A (Hyderabad) can scan QR from Phone B (USA)
2. ✅ Connection shows "CONNECTED" status on both phones  
3. ✅ File transfer starts with cyan progress percentage visible
4. ✅ File completes successfully (no stuck IN_PROGRESS)
5. ✅ TURN server logs show relay activity
6. ✅ Speed is 1-5 MB/s (normal for TURN relay)

---

## 🚀 NEXT STEPS (Optional)

If you want even better performance for international transfers:

1. **Custom Domain**: Buy a domain → Use instead of IP
2. **Cloudflare Zero Trust**: Set up managed tunneling (more secure)
3. **AWS/GCP TURN**: Use managed TURN service (better reliability)
4. **Multiple TURN Servers**: Deploy in different regions (lower latency)

Current setup handles your use case: Hyderabad ↔ USA with reasonable speeds.

---

## 📞 QUICK REFERENCE

**TURN Server**: `171.61.238.200:3478`  
**Username**: `voiddrop`  
**Password**: `voiddrop123`  
**Supabase Project**: `xwymefuepwxswgbcstjh`  
**TURN Config Updated**: ✅ Yes (external-ip=171.61.238.200)  
**App Config Updated**: ✅ Yes (DEFAULT_TURN_IP=171.61.238.200)  
**APK Ready**: ✅ Yes (app-debug.apk)  

---

*Last Updated: 2026-02-10*  
*Status: Ready for International Testing*
