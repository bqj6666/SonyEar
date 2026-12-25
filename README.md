# SonyEar

**A dedicated AOSP companion & LSPosed enhancement tool for Sony Bluetooth headphones, built with Material 3 Expressive UI.**

SonyEar runs the Sony Tandem v1/v2 engine directly inside the **App process** — meaning full headphone control works **without Root**, while optional **LSPosed** hooks bring deep AOSP integration (Google Fast Pair popup, Hearable Controls bridge, Bluetooth Device Details panel, and optional Sound Connect handover).

---

## Highlights

### Standalone (No Root Required)
- **Sony Tandem v1/v2 Engine** (SPP & BLE GATT auto-routing, capability probe, SQLite capability cache)
- **Adaptive Battery Display** — TWS (Left / Right / Case) and over-ear headsets (single battery)
- **Noise Control & Ambient Sound** — Off / ANC / Ambient, ambient level slider (1–20), Focus on Voice, Wind Noise Reduction, Speak-to-Chat, and Adaptive NC (all dynamically capability-gated)
- **Sound & Connection** — Material 3 EQ editor (official presets, Clear Bass, dynamic 5/10-band curve), DSEE / HX / Extreme / Ultimate, Connection Quality mode, LE Audio (LC3) toggle
- **Multipoint & Gestures** — Dual-device management, pairing mode, gesture presets & Quick Access
- **More Controls** — Power Off, Safe Listening readout, playback controls, Tandem raw HEX debug page
- **Ongoing Notification & Quick Settings Tile** — 3-mode ANC buttons + adaptive battery

### AOSP System Integration (Optional LSPosed)
Enable SonyEar in LSPosed and select:
- `com.google.android.gms` — Fast Pair half-sheet popup (official Sony cloud artwork or custom override, native Fast Pair deduplication) & Hearable Controls bridge
- `com.android.settings` — Connected Devices entry, Sony-only Bluetooth Device Details control panel (ANC / Ambient / Wind / DSEE / Connection Quality), and Hearable Slice fallback
- `com.sony.songpal.mdr` *(optional)* — Automatic Tandem handover lease while the official Sony Sound Connect app is active

---

## Building

Requires **JDK 21** and **Android SDK Platform 37.0** (`compileSdk = 37`, `minSdk = 32`, `targetSdk = 37`).

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew assembleRelease
```

---

## License & Attribution

SonyEar is licensed under the **GNU General Public License v3.0** (`LICENSE`).

It builds upon two GPLv3 open-source projects:
- **[Mercury000/SonyPods](https://github.com/Mercury000/SonyPods)** — Decoupled Sony Tandem v1/v2 protocol engine, capability probing, BLE/SPP transport, and protocol unit tests (`dev.sonypods.*`).
- **[bqj6666/FxxkMoondrop](https://github.com/bqj6666/FxxkMoondrop)** — Material 3 Expressive UI engine, App-process service architecture, IPC security model (`HookIpc`), and AOSP GMS/Settings LSPosed hook foundation (`io.github.bqj6666.sonyear.*`).
