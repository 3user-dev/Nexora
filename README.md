# Nexora

A Linux desktop for Android, in the spirit of Winlator. Black-and-red interface, English only for now.
Written in Kotlin (Jetpack Compose) — no HTML, no WebView.

Version: **0.1.0** (early prototype)

## What it does

- Installs an Ubuntu 22.04 (arm64) container and runs it with proot — no root required
- Installs a small graphical desktop (Openbox) with one tap, then shows it full screen in the app
- Touch controls: tap = click, drag = drag, long press = right click, two-finger drag = scroll
- On-screen keyboard plus Esc / Tab / Ctrl / Alt / arrow buttons
- Apps & games list: launch any Linux program as a window on the desktop
- Install software by typing Ubuntu package names (for example `supertux`) — no terminal needed

## How it works

```
Nexora app (Kotlin)
 ├─ proot ───────────► Ubuntu container
 │                       ├─ Xtigervnc (virtual display, 127.0.0.1:5901, password protected)
 │                       ├─ Openbox (window manager)
 │                       └─ your apps and games
 └─ built-in VNC client (Kotlin) draws the display and sends touch/keyboard input
```

## Before you build: proot is NOT included

Android only allows executing binaries that are shipped inside the APK as native libraries.
Put these into `app/src/main/jniLibs/arm64-v8a/` before building:

- `libproot.so` — a self-contained (static) proot build for Android arm64
- `libproot-loader.so` — the matching loader (optional if your build embeds it)

Without them the app builds and runs, but Home shows "Runtime: Missing" and Linux cannot start.

## Known limits (0.1.0)

- Only arm64 Linux programs run. Windows and x86 programs need Box64 / Wine (planned)
- Graphics are software-rendered (no GPU acceleration yet) — 2D and light games work best
- No sound yet
- The display is a fixed 1280×720
- First-time desktop setup downloads several hundred MB — use Wi-Fi

## Build

**GitHub (no computer needed):** push this folder to a GitHub repository. The workflow in
`.github/workflows/build.yml` builds the APK. Open the Actions tab → latest run → download
`nexora-debug-apk`.

**Android Studio:** open the folder, let it sync, press Run.

## Roadmap

1. GPU acceleration and sound
2. Box64 / Wine layer for x86 and Windows programs
3. More distributions, multiple containers
4. Per-game launch profiles and controller mapping
