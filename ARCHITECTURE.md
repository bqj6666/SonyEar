# SonyEar Architecture

## Process Model

SonyEar keeps the entire Sony Tandem protocol engine inside the **App process** (`io.github.bqj6666.sonyear`):

- `HeadsetDetectService` manages Bluetooth A2DP/HFP link tracking, 20s hard connect timeouts, 30s failure backoff, and `HeadsetRegistry` dual-identity alias checks.
- `SonyEngineManager` owns `SonyHeadphoneRepository` (`dev.sonypods.data`) and mirrors state into `BatteryStore`, `AncBridge`, `DeviceNotif`, `AncTileService`, `PopupGate`, `SonyCloudImageManager`, and `CtrlBus`.
- No hook is ever installed in `com.android.bluetooth`.

## Cross-Process IPC & Security

Every call crossing from hooked hosts back into SonyEar goes through `PrefsProvider` (`io.github.bqj6666.sonyear.prefs`) or `HearableSliceProvider` (`io.github.bqj6666.sonyear.slices`), authenticated by `HookIpc.enforceCaller()` using Binder calling UID checks against installed package UIDs (`com.google.android.gms`, `com.android.settings`, and `com.sony.songpal.mdr` for handover events only).

## Package Layout

- `app/src/main/java/dev/sonypods/` — Decoupled Sony Tandem v1/v2 protocol, transport, capability probe, LE Audio helpers, and cloud catalog model.
- `app/src/main/java/io/github/bqj6666/sonyear/` — Material 3 Expressive UI, App-process coordinator, bridges, notifications, QS tile, Settings & Slice integration, and `XposedEntry`.
- `app/src/main/java/io/github/bqj6666/sonyear/hook/` — `FastPairHookEntry`, `HalfSheetPanelHook`, `HearableControlHook`, and `SoundConnectHandoverHook`.

## Design Choices

- **Fixed 3-mode ANC contract (`SonyAncModel`)**: `0 = Off`, `1 = ANC`, `2 = Ambient Sound`, matching both Sony Tandem and Google Hearable Controls (`0x08`).
- **Strictly Sony-only UI & IPC**: Moondrop/GAIA-specific controls (Gain, LED, Spatial Audio / Head Tracking hijack, Dual-Mic ENC, Find Earbud, Prompt Tone, LHDC, 9ECA, Custom Mapping) and HyperOS/MIUI integrations are completely excluded.
- **Native Fast Pair deduplication**: When GMS launches `HalfSheetActivity` organically for a Sony headset, `FastPairHookEntry` notifies `PopupGate` (`FASTPAIR_NATIVE_SHOWN`) so the module does not show a duplicate card.
