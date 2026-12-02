#!/bin/bash
# Nexora: installs the graphical desktop inside the Linux container.
set -e
export DEBIAN_FRONTEND=noninteractive
export LANG=C.UTF-8

echo "[1/3] Updating package lists..."
apt-get update

echo "[2/3] Installing the desktop (this can take several minutes)..."
apt-get install -y --no-install-recommends \
    tigervnc-standalone-server tigervnc-common \
    x11-xserver-utils x11-utils x11-xkb-utils xauth xkb-data \
    xfonts-base fonts-dejavu-core \
    libgl1-mesa-dri \
    openbox xterm \
    ca-certificates

echo "[3/3] Finishing..."
touch /root/.nexora-desktop-ready
echo "Done. The desktop is ready."
