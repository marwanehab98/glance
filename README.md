# Glance

A Material 3 Expressive Android **Live Updates** app recreating Google Pixel's **At a Glance** features as native Android 16/17/18 promoted Live Updates — with **zero defaults**, **no root/ADB/Shizuku**, and **100% Android Advanced Protection Mode (AAPM) compatibility**.

## Features (12 Opt-In Modules)

- **Weather** — Smart event-driven rain/snow/heat/cold alerts via Open-Meteo with dynamic condition-specific icons (sunny, clear night, partly cloudy, cloudy, fog, rain, snow, thunderstorm).
- **Air Quality** — AQI threshold alerts with hysteresis via Open-Meteo Air Quality.
- **Severe Weather Alerts** — Hybrid extreme weather alerts (Open-Meteo thresholds + Pixel Weather mirror + optional WeatherAPI.com key).
- **Sports** — Live `ProgressStyle` match cards with full-color transparent team crests, club-colored half segments, global ESPN team search, and automatic all-competitions tracking for soccer clubs.
- **Finance** — Custom ticker % move alerts and market close summaries via Yahoo Finance.
- **Travel** — Calendar flight auto-detection, manual flight tracker, and airline notification mirroring.
- **Upcoming** — Calendar countdowns, in-progress `ProgressStyle` event bars, and reminder mirroring.
- **Food & Household Orders** — English & Arabic `NotificationListenerService` `ProgressStyle` Live Update promoter (with native Live Update deduplication and optional per-feature dismissal of original notifications).
- **Package Delivery** — English & Arabic courier tracking promoter.
- **Bedtime** — Bedtime mirror, optional local schedule, and next alarm awareness.
- **Connected Devices** — Bluetooth connect popup and persistent low-battery (≤20%) alert.
- **Flashlight** — Live duration timer (`MetricStyle`) with lock-screen Turn Off, step `−`/`+` actions, and a lock-screen-accessible continuous brightness slider sheet with presets (uses `CameraManager.TorchCallback` without `CAMERA` permission).

## Design & Security

- **Material 3 Expressive** dynamic wallpaper theming (`MaterialExpressiveTheme` + `MotionScheme.expressive()`), borderless pill search bars and filter chips, true edge-to-edge scrolling with matching top/bottom fadeout gradient scrims, and native edge-aware predictive back animations.
- **Android Advanced Protection Mode compatible:** Zero `AccessibilityService`, zero `SYSTEM_ALERT_WINDOW`, zero `CAMERA`, zero `READ_SMS`, strict HTTPS-only (`usesCleartextTraffic="false"` + `network_security_config.xml`), and standalone operation even without Notification Access.
- **No Defaults:** Every module toggle, watchlist, and app picker starts empty on fresh install.

## Building

Requires JDK 17+ and Android SDK 37.1 (`platforms;android-37.1`, `build-tools;37.0.0`).

```bash
./gradlew testDebugUnitTest lintRelease assembleRelease
```

For release signing, provide a keystore at `keystore/liveglance-release.jks` or set `LIVEGLANCE_STORE_PASSWORD`, `LIVEGLANCE_KEY_ALIAS`, and `LIVEGLANCE_KEY_PASSWORD`.
