# OpenClaw Standalone Android

Full standalone Android (`arm64-v8a`) port of [OpenClaw](https://openclaw.ai) (`v2026.12.6`) — runs the complete **OpenClaw Gateway**, **Control UI**, **80+ Plugins/Extensions**, **20+ Messaging Channels**, **MCP**, **Cron**, **SQLite Memory**, **Interactive CLI**, **Isolated Multi-Tab Reading Browser**, and **Native Android Companion Node** directly on-device with no external PC required.

## Architecture

- **Embedded Node.js v26.13.1 (`arm64-v8a`)**: Packaged via `jniLibs/arm64-v8a/libnode_bin.so` + `patchelf`-isolated shared libraries (`lib*_oc.so`, `useLegacyPackaging = true`, `extractNativeLibs = true`) so it executes natively under Android SELinux without Termux.
- **Bundled OpenClaw Runtime**: `openclaw@2026.12.6` + Mozilla `cacert.pem` unpacked once on first launch into `filesDir/openclaw/`.
- **Foreground Gateway Service (`LocalGatewayService`)**: Persistent `dataSync` foreground service with WakeLock ("Keep Device Awake"), optional Boot auto-start, and notification controls (Restart / Stop).
- **Control UI + Native Android Bridge (`AndroidNodeBridge`)**: Chromium WebView hosting `http://127.0.0.1:18789` with `window.OpenClawAndroid` JS bridge (device telemetry, location, TTS, clipboard, notifications, haptics, launcher apps) and PNG snapshots.
- **Desktop Parity**: Multi-tab isolated Reading Browser, interactive on-device `openclaw` CLI & Shell terminal, multi-Gateway manager + Bonjour/mDNS (`NsdManager`) LAN discovery, ClawHub `openclaw://` deep links, and Android `ACTION_SEND` share receiver.

## Build

Triggered automatically via `.github/workflows/build-apk.yml` using deterministic PKCS12 signing (`app/openclaw-signing.p12`) for seamless in-place updates.
