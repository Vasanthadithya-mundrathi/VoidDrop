# 🚀 VoidDrop International Setup - FINAL CHECKLIST

## ✅ SETUP VERIFICATION

Run this checklist to confirm everything is ready for Hyderabad ↔ USA P2P transfers.

---

## 1️⃣ TURN SERVER CONFIGURATION

### ✅ Docker Container Running
```powershell
docker ps | Select-String voiddrop-turn
# Expected: Shows container with "Up" status
```
- [ ] Container is running
- [ ] All ports visible: 3478 (TCP/UDP), 5349

### ✅ External IP Configuration  
```powershell
Get-Content _old_turn-server/turnserver.conf | Select-String "external-ip"
# Expected: external-ip=171.61.238.200
```
- [ ] external-ip is set to 171.61.238.200
- [ ] NOT 192.168.1.6 (that was for local-only)

### ✅ Credentials Configured
```powershell
Get-Content _old_turn-server/turnserver.conf | Select-String "user="
# Expected: user=voiddrop:voiddrop123
```
- [ ] Username: voiddrop
- [ ] Password: voiddrop123

### ✅ TURN Server Listening
```powershell
netstat -ano | Select-String 3478
# Expected: Multiple entries for 0.0.0.0:3478 (TCP and UDP)
```
- [ ] TCP port 3478 listening
- [ ] UDP port 3478 listening

### ✅ TURN Logs Healthy
```powershell
docker logs voiddrop-turn | Select-Object -Last 5 | Select-String "opened"
# Expected: Shows "listener opened" messages
```
- [ ] No error messages in logs
- [ ] Contains "IPv4" and "listener opened" messages

---

## 2️⃣ APP CONFIGURATION

### ✅ Default TURN IP Updated
```powershell
Get-Content app\src\main\java\com\voiddrop\app\data\repository\AppSettingsRepositoryImpl.kt | Select-String "DEFAULT_TURN_IP"
# Expected: DEFAULT_TURN_IP = "171.61.238.200"
```
- [ ] DEFAULT_TURN_IP is 171.61.238.200
- [ ] NOT 192.168.1.6

### ✅ Supabase Configured
```powershell
Get-Content local.properties | Select-String "SUPABASE"
# Expected: Shows SUPABASE_URL and SUPABASE_KEY
```
- [ ] SUPABASE_URL is set
- [ ] SUPABASE_KEY is set

### ✅ APK Built Successfully
```powershell
Get-Item app\build\outputs\apk\debug\app-debug.apk
# Expected: File exists and is recent (today's date)
```
- [ ] APK file exists
- [ ] File size > 50 MB (should be ~80-100 MB)
- [ ] Last modified time is recent

---

## 3️⃣ NETWORK CONFIGURATION

### ✅ Public IP Verified
```powershell
(Invoke-WebRequest -Uri "https://api.ipify.org" -UseBasicParsing).Content
# Expected: 171.61.238.200
```
- [ ] Your public IP is 171.61.238.200
- [ ] This hasn't changed (stable ISP IP)

### ✅ Router Port Forwarding Active
```powershell
Test-NetConnection -ComputerName 171.61.238.200 -Port 3478 -InformationLevel Detailed
# Expected: TcpTestSucceeded = True
```
- [ ] Port 3478 TCP is accessible from internet
- [ ] Port 3478 UDP is accessible (harder to test but should work)

### ✅ Firewall Not Blocking
```powershell
# Check Windows Firewall (if applicable to your setup)
Get-NetFirewallRule -DisplayName "*3478*" -ErrorAction SilentlyContinue
# Should show rules allowing TURN ports
```
- [ ] Windows Firewall allows port 3478 (or disabled for testing)
- [ ] Docker port mappings are correct

---

## 4️⃣ PRE-DEPLOYMENT VALIDATION

### ✅ Both Phones Can Access Internet
- [ ] Phone A (Hyderabad): Has working cellular/Wi-Fi internet
- [ ] Phone B (USA): Has working cellular/Wi-Fi internet
- [ ] NOT required to be on same network

### ✅ Phones Have ADB Access
```powershell
adb devices
# Expected: Lists connected phones
```
- [ ] Phone A can be reached via USB ADB
- [ ] Phone B can be reached via USB ADB (one at a time)

### ✅ Installation Package Ready
- [ ] APK file downloaded: `app/build/outputs/apk/debug/app-debug.apk`
- [ ] Size is correct (~80-100 MB)
- [ ] No corruption (try opening with Zip archiver)

---

## 5️⃣ DEPLOYMENT STEPS

### Step 1: Install APK on Phone A
```powershell
# Connect Phone A via USB
adb devices

# Install
adb install app\build\outputs\apk\debug\app-debug.apk

# Verify
adb shell pm list packages | Select-String voiddrop
```
- [ ] APK installation started
- [ ] Installation completed successfully (no "FAILURE")
- [ ] Package appears in installed apps

### Step 2: Test Phone A Locally
- [ ] Open VoidDrop app
- [ ] Check Settings → TURN Server IP shows: 171.61.238.200
- [ ] Wait for "Configuring..." → "Ready"
- [ ] Supabase should connect (20 second timeout max)

### Step 3: Install APK on Phone B
```powershell
# Disconnect Phone A
adb disconnect

# Connect Phone B
adb devices

# Install
adb install app\build\outputs\apk\debug\app-debug.apk
```
- [ ] APK installation completed on Phone B
- [ ] App opens without errors

### Step 4: Test Phone B Locally
- [ ] Open VoidDrop app
- [ ] Check Settings → TURN Server IP shows: 171.61.238.200
- [ ] Supabase connects successfully

---

## 6️⃣ CONNECTIVITY TEST - LOCAL (Same Network)

**Scenario**: Both phones on same Wi-Fi

### On Phone A:
```
1. Tap "Create Session"
2. Wait for QR code
3. Copy connection string
```
- [ ] QR code generates
- [ ] Connection string visible

### On Phone B:
```
1. Tap "Scan QR Code"
2. Camera opens
3. Scan QR from Phone A
4. Wait for "CONNECTED" message
```
- [ ] QR scan successful
- [ ] Status shows "CONNECTED"
- [ ] Phone A shows "CONNECTED"

### Test File Transfer:
```
1. On Phone B: Tap "Share Files"
2. Select small file (< 10 MB)
3. Tap "Start Transfer"
4. Watch progress on both screens
```
- [ ] Progress bar appears with cyan percentage
- [ ] File transfers successfully
- [ ] Both phones show 100% completion
- [ ] File available on Phone A

---

## 7️⃣ CONNECTIVITY TEST - INTERNATIONAL

**Scenario**: Phones on different networks (Hyderabad ↔ USA)

### Preparation:
- [ ] Phone A: Move to Hyderabad network (disconnect local Wi-Fi, use cellular)
- [ ] Phone B: Stay on USA network (cellular/Wi-Fi - doesn't matter)
- [ ] Both phones: Verify internet connectivity works

### Connection Test:
```
Phone A (Hyderabad):
1. Tap "Create Session"
2. Wait for QR code (may take up to 20 seconds)
3. Share QR code (screenshot/message)

Phone B (USA):
1. Tap "Scan QR Code"
2. Scan from screenshot
3. Wait for connection (may take 10-30 seconds)
```
- [ ] QR code generation succeeds
- [ ] Scanning doesn't timeout
- [ ] Status reaches "CONNECTED"
- [ ] TURN server logs show relay activity

### File Transfer Test:
```
1. On Phone B: Tap "Share Files"
2. Select small file (1-5 MB)
3. Tap "Start Transfer"
4. Monitor progress
```
- [ ] Transfer starts via TURN relay
- [ ] Progress shows on both screens
- [ ] Cyan percentage visible
- [ ] Transfer completes (may be slow: 1-5 MB/s)
- [ ] File successfully transferred

---

## 8️⃣ MONITORING & DEBUGGING

### If Connection Fails:

**Check 1: TURN Server Accessibility**
```powershell
# From USA network:
Test-NetConnection -ComputerName 171.61.238.200 -Port 3478

# From Hyderabad network:
# Use phone: Apps > Network > TURN Connection Tester

# Expected: Connection succeeds
```

**Check 2: TURN Logs**
```powershell
docker logs voiddrop-turn | Select-String "relay\|allocation" | Select-Object -Last 10

# Should show activity when connection attempt happens
```

**Check 3: Supabase Connectivity**
```
Phone:
1. Go to Settings
2. Check TURN Server IP: 171.61.238.200
3. Check Supabase Status

Should show:
- "Configuring..." (20 seconds)
- "Ready" (connection successful)
```

**Check 4: Router Port Forwarding**
```powershell
# Verify port-forward is still active:
# Log into router admin panel (192.168.1.1)
# Check Port Forwarding section
# Should show 3478 → 192.168.1.6
```

---

## 📊 PERFORMANCE EXPECTATIONS

### Local Network Performance
| Metric | Expected |
|--------|----------|
| Speed | 10-50 MB/s |
| Latency | 1-5 ms |
| Connection Time | 1-2 seconds |
| Reliability | ✅ Excellent (99%+) |

### International (TURN Relay) Performance
| Metric | Expected |
|--------|----------|
| Speed | 1-5 MB/s |
| Latency | 50-150 ms |
| Connection Time | 10-30 seconds |
| Reliability | ⚠️ Good (95%+, depends on ISP) |

---

## ✅ SUCCESS CRITERIA

International setup is complete when ALL of these are TRUE:

- [ ] **TURN Server**: Running with external-ip=171.61.238.200
- [ ] **App Default**: Changed to 171.61.238.200
- [ ] **APK Built**: Successfully compiled with new configs
- [ ] **Port Forwarding**: Active (171.61.238.200:3478 → 192.168.1.6)
- [ ] **Local Test Passed**: File transfer works on same Wi-Fi
- [ ] **International Connection**: Phones connect via TURN relay
- [ ] **File Transfer Works**: Data transfers successfully between Hyderabad ↔ USA
- [ ] **Progress Display**: Cyan percentage visible during transfers
- [ ] **TURN Logs**: Show relay activity during international transfers

---

## 🚨 CRITICAL ISSUES & FIXES

| Issue | Fix | Verified |
|-------|-----|----------|
| "Connection Timeout" | Router needs port forward 3478→192.168.1.6 | [ ] |
| "TURN IP showing 192.168.1.6" | App needs rebuild after config change | [ ] |
| "Port 3478 blocked externally" | Check ISP/router firewall, try port 5349 instead | [ ] |
| "Supabase timeout error" | Check internet, wait 20 seconds, restart app | [ ] |
| "File stuck IN_PROGRESS" | Should be fixed (error checking added), restart app | [ ] |

---

## 📋 ADMIN TASK LIST

Complete in this order:

1. [ ] **Verify TURN Configuration**
   ```powershell
   Get-Content _old_turn-server/turnserver.conf | Select-String "external-ip"
   ```

2. [ ] **Verify App Configuration**
   ```powershell
   Get-Content app\src\main\java\com\voiddrop\app\data\repository\AppSettingsRepositoryImpl.kt | Select-String "DEFAULT_TURN_IP"
   ```

3. [ ] **Verify APK Built**
   ```powershell
   Get-Item app\build\outputs\apk\debug\app-debug.apk
   ```

4. [ ] **Verify Public IP**
   ```powershell
   (Invoke-WebRequest -Uri "https://api.ipify.org" -UseBasicParsing).Content
   ```

5. [ ] **Verify Port Forwarding Active**
   ```powershell
   Test-NetConnection -ComputerName 171.61.238.200 -Port 3478
   ```

6. [ ] **Install APK on Phone A** (Hyderabad)
   ```powershell
   adb install app\build\outputs\apk\debug\app-debug.apk
   ```

7. [ ] **Install APK on Phone B** (USA)
   ```powershell
   adb install app\build\outputs\apk\debug\app-debug.apk
   ```

8. [ ] **Test Local Connectivity** (same Wi-Fi)

9. [ ] **Test International Connectivity** (different networks)

10. [ ] **Monitor TURN Logs during transfer**
    ```powershell
    docker logs -f voiddrop-turn
    ```

---

## 📞 QUICK REFERENCE

**Your Public IP**: 171.61.238.200  
**TURN Port**: 3478 (TCP/UDP)  
**TURN Credentials**: voiddrop / voiddrop123  
**Supabase Project**: xwymefuepwxswgbcstjh  
**APK Location**: app/build/outputs/apk/debug/app-debug.apk  
**Config Files Updated**: ✅ turnserver.conf, AppSettingsRepositoryImpl.kt  

---

## 🎯 YOU'RE READY WHEN

Console shows:
```
✅ TURN server running with port 3478 open
✅ External IP: 171.61.238.200
✅ Port forwarding active (router configured)
✅ APK built with public IP settings
✅ Supabase credentials in local.properties
```

Phones show:
```
✅ Both apps installed
✅ Settings → TURN IP shows: 171.61.238.200
✅ Supabase status: Ready
✅ Can create session on Phone A
✅ Can scan QR code on Phone B
✅ Connection reaches "CONNECTED"
✅ Files transfer with progress %
```

**When ALL above are checked ✅, international P2P file transfer is ready!**

---

*Final Status Check: 2026-02-10 17:57 UTC*  
*Setup Status: READY FOR TESTING*  
*Last Component Updated: App Configuration (DEFAULT_TURN_IP)*  
*Last Item: APK Build (BUILD SUCCESSFUL)*
