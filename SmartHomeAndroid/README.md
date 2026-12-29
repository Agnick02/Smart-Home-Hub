# Smart Home Hub — Standalone Android App + Native Home-Screen Widget

A 100% phone-only native Android app (Kotlin + Jetpack Compose + Home-Screen `AppWidgetProvider`) to control all four of your devices **with your PC completely turned off**.

## All 4 Devices Built In (Phone-Only)
1. **V-Guard Smart Pro 1200 (Inverter)** — Direct Android **Offline BLE GATT** (`0003cdd0/cdd1/cdd2`, 8-byte binary frames, TX telemetry notifications). **Zero PC, zero internet.**
2. **Wipro Next 20W Batten (`DS12000`)** — Direct Android **Local Wi-Fi Tuya v3.3 LAN** (TCP port `6668`, AES-128-ECB + CRC32). **Zero PC, works offline on home Wi-Fi.**
3. **Atomberg Aris Contour Smart (Fan)** — Direct **Atomberg Developer API v2** from Android (auto 24h JWT refresh, 6 speeds + Boost, Moonbeam LED, Sleep, Timers). **Zero PC needed.**
4. **Samsung Bespoke 396L Fridge (`RT41HG6A22S8HL`)** — Direct **Samsung SmartThings REST API v1** from Android (Fridge/Freezer setpoints, Power Cool/Freeze, 5-in-1 Convertible modes, live temp sync). **Zero PC needed.**
5. **Native Android Home-Screen Widget** — Long-press your Android home screen → **Widgets** → **Smart Home Hub** (4×2 resizable quick controls for all 4 devices right on your front screen!).

## Redmi Pad / Xiaomi HyperOS (Android 14) Tips
- The dashboard automatically switches to a **2×2 tablet control panel** on your Redmi Pad (and 1-column on phones), with safe HyperOS status/taskbar padding.
- **Keep the Home-Screen Widget instant on HyperOS:** Go to **Settings → Apps → Smart Home Hub → Battery → No restrictions** (and enable **Autostart** if listed) so HyperOS never pauses widget tap actions.
- **To add the front-screen widget:** Pinch inward on your Redmi Pad home screen → tap **Widgets** → **Android widgets** → drag **Smart Home Hub** onto your home screen (resizable).

## How to Build the Installable `.apk`

### Option A — Build in the Cloud via GitHub Actions (No Android Studio needed!)
1. Create a free repository on GitHub and upload this `SmartHomeAndroid` folder.
2. Open the **Actions** tab → click **Build Android APK** (runs automatically on push via `.github/workflows/build-apk.yml`).
3. Download the **`SmartHomeHub-APK`** artifact, copy `app-debug.apk` to your Android phone, and tap to install.

### Option B — Build Locally with Android Studio
1. Install **Android Studio** on Windows.
2. Open `C:\Users\Overlord\Documents\SmartHomeAndroid`.
3. Plug in your Android phone (USB Debugging ON) and click **Run ▶**, or click **Build → Build Bundle(s) / APK(s) → Build APK(s)** to generate `app-debug.apk`.
