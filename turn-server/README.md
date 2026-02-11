# VoidDrop Self-Hosted TURN Server

A Docker-based TURN server for VoidDrop P2P file transfers.

## Quick Start

```powershell
# Start the server
.\start.ps1

# Or manually
docker-compose up -d
```

## Configuration

| Setting | Value |
|---------|-------|
| TURN Port | 3478 (UDP/TCP) |
| TLS Port | 5349 |
| Username | `voiddrop` |
| Password | `voiddrop123` |

## Firewall Setup

Allow these ports in Windows Firewall:
- **3478** (UDP + TCP) - TURN server
- **5349** (UDP + TCP) - TLS
- **49152-65535** (UDP) - Relay ports

```powershell
# Run as Administrator
netsh advfirewall firewall add rule name="VoidDrop TURN UDP" dir=in action=allow protocol=UDP localport=3478
netsh advfirewall firewall add rule name="VoidDrop TURN TCP" dir=in action=allow protocol=TCP localport=3478
netsh advfirewall firewall add rule name="VoidDrop Relay" dir=in action=allow protocol=UDP localport=49152-65535
```

## Commands

```powershell
# View logs
docker logs -f voiddrop-turn

# Stop server
docker-compose down

# Rebuild
docker-compose build --no-cache
```
