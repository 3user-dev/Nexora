#!/bin/bash
# Nexora: starts the virtual display and the window manager inside the container.
export HOME=/root USER=root LANG=C.UTF-8
export DISPLAY=:1
export XDG_RUNTIME_DIR=/tmp/runtime-root

mkdir -p "$XDG_RUNTIME_DIR" /tmp/.X11-unix
chmod 700 "$XDG_RUNTIME_DIR"
chmod 1777 /tmp/.X11-unix
rm -f /tmp/.X1-lock /tmp/.X11-unix/X1

XVNC="$(command -v Xtigervnc || command -v Xvnc)"
if [ -z "$XVNC" ]; then
    echo "Display server (Xvnc) not found. Re-run 'Prepare desktop'."
    exit 1
fi

"$XVNC" :1 \
    -geometry @WIDTH@x@HEIGHT@ -depth 24 \
    -rfbport 5901 -interface 127.0.0.1 \
    -SecurityTypes VncAuth -PasswordFile /root/.vnc/passwd \
    -AlwaysShared -nolisten tcp &
XPID=$!

for i in $(seq 1 60); do
    [ -S /tmp/.X11-unix/X1 ] && break
    sleep 0.25
done

xsetroot -solid '#120405' 2>/dev/null || true
openbox &

wait $XPID
