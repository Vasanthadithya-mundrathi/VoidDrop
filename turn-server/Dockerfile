# VoidDrop TURN Server
# Based on coturn - high-performance TURN/STUN server

FROM coturn/coturn:latest

# Copy custom configuration
COPY turnserver.conf /etc/turnserver.conf

# Expose TURN ports
# 3478: TURN/STUN (UDP + TCP)
# 5349: TURN/STUN over TLS
# 49152-65535: Relay ports for media
EXPOSE 3478/udp 3478/tcp 5349/udp 5349/tcp 49152-65535/udp

# Run coturn with our config
CMD ["turnserver", "-c", "/etc/turnserver.conf", "-v"]
