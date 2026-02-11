# 🚀 VoidDrop - QUICK START REFERENCE

## ONE-PAGE SETUP GUIDE

---

## 📊 CURRENT STATUS

```
✅ TURN Server Config Updated:        external-ip=171.61.238.200
✅ App Config Updated:                DEFAULT_TURN_IP=171.61.238.200
✅ TURN Container Restarted:          docker restart voiddrop-turn
✅ APK Rebuilt Successfully:          app/build/outputs/apk/debug/app-debug.apk
✅ Your Public IP:                    171.61.238.200
⏳ Router Port Forwarding:            NEEDS YOUR CONFIGURATION
```

---

## 🎯 YOUR IMMEDIATE ACTION ITEMS

### #1: Configure Router (CRITICAL)
```
1. Go to: http://192.168.1.1 (admin panel)
2. Find: Port Forwarding settings
3. Add Rule 1:  UDP 3478 → 192.168.1.6:3478
4. Add Rule 2:  TCP 3478 → 192.168.1.6:3478
5. Save and wait 1-2 minutes
```

**Verify it worked**:
```powershell
Test-NetConnection -ComputerName 171.61.238.200 -Port 3478
# Should show: TcpTestSucceeded = True
```

---

### #2: Install APK on Both Phones

**Phone A (Hyderabad)**:
```powershell
adb devices
adb install app\build\outputs\apk\debug\app-debug.apk
```

**Phone B (USA)**:
```powershell
adb disconnect
adb devices
adb install app\build\outputs\apk\debug\app-debug.apk
```

---

### #3: Test Locally First

**Both phones on SAME Wi-Fi**:

1. **Phone A**: Open VoidDrop → "Create Session"
2. **Phone B**: "Scan QR Code" → Scan from Phone A
3. **Verify**: Both show "CONNECTED"
4. **Transfer**: Phone B sends small file (< 10 MB)
5. **Watch**: Cyan percentage: "25%", "50%", "100%"
6. **Confirm**: File received on Phone A

---

### #4: Test Internationally

**Phones on DIFFERENT networks**:

1. **Phone A**: Leave Wi-Fi, use cellular (Hyderabad)
2. **Phone B**: Use any internet (USA)
3. **Phone A**: "Create Session"
4. **Phone B**: Scan QR code
5. **Wait**: Should connect (10-30 seconds)
6. **Transfer**: Send file
7. **Monitor**: `docker logs -f voiddrop-turn` in terminal
8. **Speed**: Expect 1-5 MB/s (slower than local, but working!)

---

## 📱 APP SETTINGS TO VERIFY

After installing, check on each phone:

**Settings Screen**:
```
TURN Server IP:        171.61.238.200 ✅
TURN Server Port:      3478 ✅
Supabase Status:       Ready (or Configuring...) ✅
```

---

## 🔧 TROUBLESHOOTING QUICK FIX

| Problem | Quick Fix |
|---------|-----------|
| "Connection Timeout" | Check: `Test-NetConnection 171.61.238.200 3478` - If fails, router not configured |
| "Takes 20 seconds to connect" | Normal - wait. Supabase timeout is 20 sec |
| "File stuck IN_PROGRESS" | Restart app - should be fixed, but network issues can cause this |
| "Slow speed 1-5 MB/s" | Normal for TURN relay. This is expected |
| "Cyan percentage not showing" | Rebuild APK - old APK didn't have this feature |

---

## 📞 QUICK REFERENCE

| Info | Value |
|------|-------|
| Your Public IP | 171.61.238.200 |
| TURN Server Port | 3478 |
| TURN Username | voiddrop |
| TURN Password | voiddrop123 |
| APK File | `app/build/outputs/apk/debug/app-debug.apk` |
| TURN Config | `_old_turn-server/turnserver.conf` |
| Docker Container | voiddrop-turn |

---

## ✅ SUCCESS CHECKLIST

When ALL of these are TRUE, you're done:

- [ ] Port forwarding configured in router
- [ ] `Test-NetConnection 171.61.238.200 3478` returns TRUE
- [ ] APK installed on Phone A
- [ ] APK installed on Phone B
- [ ] Local test passed (same Wi-Fi transfer works)
- [ ] International test passed (different networks)
- [ ] File transfer shows cyan percentage
- [ ] Speed is 1-5 MB/s (normal for TURN)
- [ ] Can repeat transfers multiple times

---

## 📚 FULL DOCUMENTATION

Detailed guides available in workspace:

1. **SETUP_SUMMARY.md** - What was done & why
2. **INTERNATIONAL_SETUP.md** - Full deployment guide  
3. **ROUTER_PORTFORWARD_SETUP.md** - Router config steps
4. **FINAL_CHECKLIST.md** - Complete verification checklist
5. **CHANGELOG.md** - Detailed change log

---

## 🚨 CRITICAL: Don't Forget Router!

Without port forwarding, nothing works internationally.

```
❌ Missing Port Forward → Only local Wi-Fi works
✅ Port Forward Configured → Works Worldwide
```

***Router config is the single most important step.***

---

## ⏱️ TOTAL TIME ESTIMATE

| Task | Time |
|------|------|
| Configure router | 5-10 min |
| Install on both phones | 10 min |
| Test locally | 10 min |
| Test internationally | 15-20 min |
| **TOTAL** | **40-50 min** |

---

## 🎯 WHAT YOU'LL HAVE AFTER

A completely functional **international P2P file transfer app**:

- ✅ Phone in Hyderabad sends files to USA phone
- ✅ Files encrypted end-to-end (only you see content)
- ✅ Progress percentage shown during transfer
- ✅ Speed: 1-5 MB/s (normal for relay = normal is 1-5!)
- ✅ Works on any internet (carrier, Wi-Fi, etc)
- ✅ No cloud storage = instant + private

---

## 🔍 VERIFY EVERYTHING IS READY

```powershell
# Check TURN Server
docker ps | Select-String voiddrop-turn
# Should show: Up

# Check Config
Get-Content _old_turn-server/turnserver.conf | Select-String external-ip
# Should show: 171.61.238.200

# Check App Config
Get-Content app/src/main/java/com/voiddrop/app/data/repository/AppSettingsRepositoryImpl.kt | Select-String DEFAULT
# Should show: 171.61.238.200

# Check APK
Get-Item app\build\outputs\apk\debug\app-debug.apk
# Should exist and be big (~80 MB)

# Check Public IP
(Invoke-WebRequest -Uri "https://api.ipify.org" -UseBasicParsing).Content
# Should show: 171.61.238.200
```

All showing correct values? → **You're ready to go!**

---

## 💬 SUPPORT

If something doesn't work:

1. **Check logs**: `docker logs voiddrop-turn | Select-String relay`
2. **Verify router**: `Test-NetConnection 171.61.238.200 3478`
3. **Restart TURN**: `docker restart voiddrop-turn`
4. **Rebuild app**: `gradlew clean assembleDebug`
5. **Read guides**: Check `ROUTER_PORTFORWARD_SETUP.md` or `FINAL_CHECKLIST.md`

---

## 🎓 TECHNICAL SUMMARY

```
Phones in different networks (Hyderabad ↔ USA)
        ↓
Supabase handles signaling (Pairing)
        ↓
TURN server at 171.61.238.200:3478 relays files
        ↓
File appears on Phone B
        ↓
Success! ✅
```

---

*Start with router configuration. That's your first step.*

*Everything else is already done and waiting.*

**Let's go! 🚀**

---

*Last Updated: 2026-02-10 18:00 UTC*
*Setup Status: READY FOR USER ACTION*
