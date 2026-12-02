# Home Assistant for Android 4.3

A lightweight native Home Assistant client for legacy Android devices (API 18+), built for the Gigaset SL930
landline phone: single core 1 GHz CPU, 512 MB of RAM, 320×480 dp mdpi screen.

The official companion app needs Android 6+ and a modern WebView. This app draws dashboards natively instead,
using the Home Assistant WebSocket API, and looks as close as possible to the official app.

## Features

- Onboarding: server discovery (Zeroconf), login with username/password (and MFA), device registration.
- Session kept with refresh tokens; internal URL on the home Wi-Fi, external URL elsewhere.
- Lovelace dashboards, rendered natively:
  - masonry, sections, panel and sidebar views; badges; subviews; visibility conditions;
  - cards: entities, glance, vertical/horizontal stack, grid (more to come);
  - an auto-generated dashboard (by area, then by domain) when none is configured.
- Frontend parity for names, states, units and icons (translations and icon translations from the server).
- More-info dialog with controls per domain (lights, fans, covers, climate, media players...).
- Entity search, persistent notifications, Assist (text).
- Companion features: notifications over the WebSocket push channel (no Firebase needed), device sensors
  (battery, Wi-Fi, phone state, storage...), home screen entity widget.

## Performance

- Plain Java, no third party libraries; views are created in code (no XML inflation) and most rows are drawn
  on a single canvas view.
- Entity updates use the compressed `subscribe_entities` format and are coalesced; only the cards watching a
  changed entity are refreshed.
- Configs, registries, translations and dashboards are cached on disk so the UI is shown instantly at startup.
- Material Design Icons come from a bundled font (glyph lookup by binary search), not from images.

## Building

Requirements: JDK 17 and the Android SDK (platform 34, build tools 34.0.0).

```
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

The release build is signed with the standard debug key (`~/.android/debug.keystore`).

## Tools

- `tools/gen_mdi.py`: builds `assets/mdi.ttf` and the icon name table `assets/mdi.bin` from `@mdi/font`.
- `tools/gen_icons.py`: launcher and notification icons from the Home Assistant logo.
- `tools/gen_fonts.sh`: Latin subset of Roboto Medium (Android 4.3 has no medium weight).
