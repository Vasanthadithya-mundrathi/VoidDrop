# Port Forwarding Configuration - VoidDrop TURN Server

## 🎯 Configuration Details

Use these exact values in your router's port forwarding settings:

---

## Rule 1: UDP Port Forward

| Field | Value |
|-------|-------|
| **WAN Interface** | WAN0 (or your active WAN) |
| **Active** | ✅ Yes/Enabled |
| **Protocol** | UDP |
| **Start Port (WAN)** | 3478 |
| **End Port (WAN)** | 3478 |
| **Local IP Address** | 192.168.1.6 |
| **Start Port (Local)** | 3478 |
| **End Port (Local)** | 3478 |

---

## Rule 2: TCP Port Forward

| Field | Value |
|-------|-------|
| **WAN Interface** | WAN0 (or your active WAN) |
| **Active** | ✅ Yes/Enabled |
| **Protocol** | TCP |
| **Start Port (WAN)** | 3478 |
| **End Port (WAN)** | 3478 |
| **Local IP Address** | 192.168.1.6 |
| **Start Port (Local)** | 3478 |
| **End Port (Local)** | 3478 |

---

## ✅ Step-by-Step Entry Process

### In Your Router Admin Panel:

1. **Navigate to Port Forwarding Section**
   - Go to: http://192.168.1.1 (your router IP)
   - Find: "Port Forwarding" or "Virtual Server"
   - Look for: WAN0 configuration area

2. **Add First Rule (UDP)**
   ```
   WAN Interface:      WAN0
   Active:             ☑ (Checked)
   Protocol:           UDP
   Start Port:         3478
   End Port:           3478
   Local IP Address:   192.168.1.6
   Start Port Local:   3478
   End Port Local:     3478
   ```
   - Click: **Add** or **Save**

3. **Add Second Rule (TCP)**
   ```
   WAN Interface:      WAN0
   Active:             ☑ (Checked)
   Protocol:           TCP
   Start Port:         3478
   End Port:           3478
   Local IP Address:   192.168.1.6
   Start Port Local:   3478
   End Port Local:     3478
   ```
   - Click: **Add** or **Save**

4. **Apply Changes**
   - Click: **Apply** or **Save** (wait for confirmation)
   - Router may restart (1-2 minutes)

---

## 🔍 Verification Command

After saving, run this PowerShell command to verify:

```powershell
Test-NetConnection -ComputerName 171.61.238.200 -Port 3478 -InformationLevel Detailed
```

**Expected Result**:
```
TcpTestSucceeded: True
```

If you see `True`, port forwarding is working! ✅

---

## 📝 Summary

| Protocol | WAN Port | Local IP | Local Port | Status |
|----------|----------|----------|------------|--------|
| UDP | 3478 | 192.168.1.6 | 3478 | ⏳ To Configure |
| TCP | 3478 | 192.168.1.6 | 3478 | ⏳ To Configure |

---

## 🔐 Notes

- Both rules **must** be added (UDP and TCP)
- WAN0 is your internet-facing interface
- 192.168.1.6 is your laptop's local IP
- Port 3478 is the TURN server port
- After saving, wait 2-3 minutes for router to apply changes

---

**When this is configured correctly, your phones will be able to connect internationally!**
