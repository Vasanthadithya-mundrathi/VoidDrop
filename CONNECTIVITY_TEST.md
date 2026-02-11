# VoidDrop Connectivity Troubleshooting

## Quick Checklist

### On Each Phone:
- [ ] Connected to home Wi-Fi (not mobile data)
- [ ] Wi-Fi name matches between devices
- [ ] Can open websites (e.g., google.com) in browser
- [ ] VoidDrop app has network permission enabled
- [ ] TURN Server IP is set to `192.168.1.6` in app settings

### What to Tell Me:
1. **App Status:**
   - [ ] Shows error message? (What is it?)
   - [ ] Shows loading spinner?
   - [ ] Instantly shows "DISCONNECTED"?
   - [ ] Shows "CONNECTED"?

2. **Network:**
   - [ ] Both phones on same Wi-Fi: YES / NO
   - [ ] Phones can see each other's IP? (Try pinging from one phone to another)
   - [ ] Phone Wi-Fi IP address: `192.168.x.x` (Tell me the last digit)

3. **App Logs (Enable in App):**
   - [ ] Can you take a screenshot of the app?
   - [ ] What happens when you tap SEND or RECEIVE?

---

## Laptop Diagnostics:

### Check TURN Server:
Run this on your laptop:
```powershell
docker ps | findstr voiddrop-turn
netstat -an | findstr 3478
```

### Monitor Live Logs:
```powershell
docker logs -f voiddrop-turn
```

Then try connecting from phone and watch for connection attempts.

---

## If Signaling Fails:

The app won't work without Supabase connectivity. Make sure:
1. Supabase URL is correct: `https://xwymefuepwxswgbcstjh.supabase.co`
2. Supabase API Key is set
3. You built the app AFTER setting local.properties

