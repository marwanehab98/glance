# Glance

A Material 3 Expressive Android **Live Updates** app recreating Google Pixel's **At a Glance** features as native Android 16/17/18 promoted Live Updates — with **zero defaults**, **no root/ADB/Shizuku**, and **100% Android Advanced Protection Mode (AAPM) compatibility**.

## Features (12 Opt-In Modules)

- **Weather** — Smart event-driven rain/snow/heat/cold alerts via Open-Meteo with dynamic condition-specific icons (sunny, clear night, partly cloudy, cloudy, fog, rain, snow, thunderstorm).
- **Air Quality** — AQI threshold alerts with hysteresis via Open-Meteo Air Quality.
- **Severe Weather Alerts** — Hybrid extreme weather alerts (Open-Meteo thresholds + Pixel Weather mirror + optional WeatherAPI.com key).
- **Sports** — Live `ProgressStyle` match cards with full-color transparent team crests, club-colored half segments, global ESPN team search, and automatic all-competitions tracking for soccer clubs.
- **Finance** — Custom ticker % move alerts and market close summaries via Yahoo Finance.
- **Travel** — Calendar flight auto-detection, manual flight tracker, and on-device AI airline notification mirroring.
- **Upcoming** — Direct `CalendarContract.Reminders` support (honoring each event's custom reminders like 1 day / 2 hours before, plus all-day birthdays), countdowns, in-progress `ProgressStyle` event bars, and Google Calendar/Tasks reminder mirroring.
- **Food & Household Orders** — On-device **LiteRT-LM** AI classifier (**Gemma 4 E2B** / **Qwen3 0.6B**, 100% offline Apache 2.0) that understands English, Arabic, and Franco-Arabic order updates while ignoring promos and ads, promoted as `ProgressStyle` Live Updates with deep-link tap routing and optional dismissal of original notifications.
- **Package Delivery** — On-device **LiteRT-LM** AI courier & shipment status promoter with deep-link tap routing.
- **Bedtime** — Bedtime mirror, optional local schedule, and next alarm awareness.
- **Connected Devices** — Bluetooth connect popup and persistent low-battery (≤20%) alert.
- **Flashlight** — Live duration timer (`MetricStyle`) with lock-screen Turn Off, step `−`/`+` actions, and a flash-free lock-screen-accessible continuous brightness slider sheet with presets (uses `CameraManager.TorchCallback` without `CAMERA` permission).

## Design & Security

- **Material 3 Expressive** dynamic wallpaper theming (`MaterialExpressiveTheme` + `MotionScheme.expressive()`), geometric eye + sparkle adaptive icon, borderless pill search bars and filter chips, true edge-to-edge scrolling with matching top/bottom fadeout gradient scrims, and native edge-aware predictive back animations.
- **On-Device Offline AI:** Powered by Google's **LiteRT-LM** inside Glance's own process with free, ungated Apache 2.0 models (**Gemma 4 E2B** and **Qwen3 0.6B**) or local `.litertlm` imports — zero cloud APIs, zero login, auto GPU → CPU fallback, and automatic idle unloading.
- **Android Advanced Protection Mode compatible:** Zero `AccessibilityService`, zero `SYSTEM_ALERT_WINDOW`, zero `CAMERA`, zero `READ_SMS`, strict HTTPS-only (`usesCleartextTraffic="false"` + `network_security_config.xml`), and standalone operation even without Notification Access.
- **No Defaults:** Every module toggle, watchlist, app picker, and on-device AI model starts empty/off on fresh install.

## Building

Requires JDK 17+ and Android SDK 37.1 (`platforms;android-37.1`, `build-tools;37.0.0`).

```bash
./gradlew testDebugUnitTest lintRelease assembleRelease
```

For release signing, provide a keystore at `keystore/liveglance-release.jks` or set `LIVEGLANCE_STORE_PASSWORD`, `LIVEGLANCE_KEY_ALIAS`, and `LIVEGLANCE_KEY_PASSWORD`.
