# Router Port Forwarding Setup for VoidDrop TURN Server

## 🔌 CRITICAL: Router Configuration for International Access

Your TURN server is running on your laptop at `192.168.1.6:3478`, but your public IP is `171.61.238.200`.

For this to work, your router MUST forward incoming traffic from `171.61.238.200:3478` to your local machine `192.168.1.6:3478`.

---

## 📋 ROUTER PORT FORWARDING STEPS

*These steps are typical for most modern routers. Your router's interface may vary.*

### Step 1: Access Your Router Admin Panel
1. Open web browser
2. Go to: `http://192.168.1.1` or `http://192.168.0.1`
3. Log in with admin credentials (default is often `admin/admin`)

### Step 2: Find Port Forwarding Settings
- Look for sections named:
  - "Port Forwarding"
  - "Virtual Server"
  - "Port Range Forwarding"
  - "Advanced" → "NAT" or "Port Forwarding"

### Step 3: Create Port Forwarding Rules

**For UDP (Real-time data relay):**
- **External Port**: `3478`
- **Protocol**: `UDP`
- **Internal IP**: `192.168.1.6`
- **Internal Port**: `3478`

**For TCP (Fallback & control):**
- **External Port**: `3478`
- **Protocol**: `TCP`
- **Internal IP**: `192.168.1.6`
- **Internal Port**: `3478`

**Optional - TLS (for secure TURN):**
- **External Port**: `5349`
- **Protocol**: `TCP/UDP`
- **Internal IP**: `192.168.1.6`
- **Internal Port**: `5349`

### Step 4: Save and Apply
1. Click "Apply" or "Save"
2. Router will restart (may take 1-2 minutes)
3. Wait for all lights to stabilize

### Step 5: Verify Port Forwarding

```powershell
# From USA phone or another internet connection:
Test-NetConnection -ComputerName 171.61.238.200 -Port 3478

# If successful, you should see:
# TcpTestSucceeded: True
# This means port 3478 is accessible from internet
```

---

## 🔍 VERIFY YOUR PUBLIC IP IS CORRECT

```powershell
# Confirm public IP (should be 171.61.238.200)
(Invoke-WebRequest -Uri "https://api.ipify.org" -UseBasicParsing).Content
```

---

## ⚠️ IMPORTANT SECURITY NOTES

1. **Port 3478 is now OPEN to the internet**
   - This is required for international TURN relay
   - TURN has built-in authentication (username/password)
   - Standard and safe for TURN servers

2. **CREDENTIALS ARE REQUIRED**
   - Internet access to TURN requires: `voiddrop / voiddrop123`
   - Anonymous access is disabled in config

3. **MONITOR USAGE**
   - Check TURN logs regularly: `docker logs voiddrop-turn`
   - Verify only your phones are using it
   - Block unknown connections if needed

4. **DISABLE WHEN DONE (Optional)**
   - If you stop VoidDrop, remove the port forward
   - Or keep it running for always-available P2P

---

## 🧪 TESTING PORT FORWARDING

### Test 1: From USA Network
```powershell
# On USA phone or computer:
# Download "Turns" app or use command line:

# Linux/Mac:
timeout 2 bash -c 'cat < /dev/null > /dev/tcp/171.61.238.200/3478'

# Windows (PowerShell):
Test-NetConnection -ComputerName 171.61.238.200 -Port 3478

# Expected: Should connect (TcpTestSucceeded = True)
```

### Test 2: From Hyderabad Network  
```powershell
# On Hyderabad phone:
# Open command line / terminal:

# Test TCP connection
telnet 171.61.238.200 3478
# Should hang briefly then close (connection successful)

# Test UDP (requires special tools):
# Use TURNS client or packet sniffer
```

### Test 3: Check TURN Server Logs
```powershell
# On laptop where TURN is running:
docker logs voiddrop-turn | Select-String "connection\|allocation\|relay"

# You should see log entries when phone connects
```

---

## 🛠️ TROUBLESHOOTING

### Problem: Port Forwarding Not Working
**Check list:**
- [ ] You're inside the admin panel (not the main router login)
- [ ] You saved the changes (clicked "Apply" or "Save")
- [ ] Router has restarted (wait 2-3 minutes)
- [ ] Internal IP `192.168.1.6` matches your laptop's IP
- [ ] External port matches internal port (both 3478)
- [ ] Protocol is correct (both UDP and TCP)

### Problem: Port Forwarding Exists But Still Not Working
```powershell
# Verify TURN server is actually running:
docker ps | Select-String voiddrop-turn
# Should show: "Up" status

# Check TURN is listening on correct port:
netstat -ano | Select-String 3478
# Should show: 0.0.0.0:3478 (means all interfaces)

# If TURN is down:
docker start voiddrop-turn
```

### Problem: Port Forwarding But TURN Connection Fails
```powershell
# Verify external-ip in config:
Get-Content _old_turn-server/turnserver.conf | Select-String "external-ip"
# Should show: external-ip=171.61.238.200

# If different, restart TURN:
docker restart voiddrop-turn

# Check logs:
docker logs voiddrop-turn | Select-String "external-ip"
```

---

## 📊 Network Flow Diagram

```
INTERNET
  ↓
Phone B (USA) - Wants to reach: 171.61.238.200:3478
  ↓
ISP/Router Port Forwards: 171.61.238.200:3478 → 192.168.1.6:3478
  ↓
Your Router (192.168.1.1)
  ↓
Your Laptop (192.168.1.6) - TURN Server Running ✅
  ↓
Docker Container (voiddrop-turn) - Listening 0.0.0.0:3478
  ↓
Data relayed back to Phone B
```

---

## ⏱️ TIMING EXPECTATIONS

| Step | Time | Notes |
|------|------|-------|
| Entering Admin Panel | 30 sec | Usually http://192.168.1.1 |
| Finding Port Forward Settings | 1-2 min | Location varies by router |
| Adding Port Forward Rules | 1-2 min | Need to add 2 rules (TCP+UDP) |
| Router Restart | 1-2 min | Automatic reboot |
| Testing Connectivity | 1 min | Verify with `Test-NetConnection` |
| **Total Time** | **5-10 min** | One-time setup |

---

## ✅ SUCCESS INDICATORS

Port forwarding is working when:
1. ✅ `Test-NetConnection 171.61.238.200 3478` returns `TcpTestSucceeded: True`
2. ✅ `docker logs voiddrop-turn` shows "Relay opened" when phone connects
3. ✅ Phone in USA can scan QR code from Hyderabad phone
4. ✅ File transfer works with cyan progress percentage visible

---

## 📞 QUICK PORT FORWARD CHECKLIST

```
Router Model: _____________________
Admin IP: 192.168.1.1 or 192.168.0.1
Admin Username: _____________________
Admin Password: _____________________

Port Forward Rules Created:
□ UDP 3478 → 192.168.1.6:3478
□ TCP 3478 → 192.168.1.6:3478
□ (Optional) TLS 5349 → 192.168.1.6:5349

Tested:
□ Port 3478 accessible from external network
□ TURN server logs show relay activity
□ Both phones can establish connection
□ Files transfer with progress showing
```

---

## 🚨 IMPORTANT: If Your Router Doesn't Support Port Forwarding

Some routers/ISPs don't allow port forwarding (especially mobile hotspots or corporate networks).

**Workarounds:**
1. Use a wired connection to a proper router
2. Use Cloudflare Tunnel (HTTP tunneling - less ideal for TURN)
3. Use a cloud TURN server (AWS, Google Cloud, etc.)

For now, try option 1: plug your laptop into a home Wi-Fi router that supports port forwarding.

---

*Last Updated: 2026-02-10*
*Required For: International VoidDrop Setup*
