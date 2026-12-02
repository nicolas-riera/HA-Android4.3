# Home Assistant for Android 4.3

A lightweight native Home Assistant client for legacy Android devices (API 18+), built for the Gigaset SL930
landline phone: single core 1 GHz CPU, 512 MB of RAM, 320×480 dp mdpi screen.

The official companion app needs Android 6+ and a modern WebView. This app draws dashboards natively instead,
using the Home Assistant WebSocket API, and looks as close as possible to the official app.

## Features

- Onboarding: server discovery (Zeroconf), login with username/password (and MFA), device registration.
- Session kept with refresh tokens; internal URL on the home Wi-Fi, external URL elsewhere.
- The "Overview" home panel of Home Assistant 2026 (favorites, suggested entities, summaries, areas), its
  area, light, climate, security and maintenance views, in a dark theme matching the frontend.
- Lovelace dashboards, rendered natively:
  - masonry, sections, panel and sidebar views; badges; subviews; visibility conditions;
  - cards: tile, heading, area, entities, glance, markdown, stacks, grid and the home strategy cards;
  - an auto-generated dashboard (by area, then by domain) when none is configured.
- Frontend parity for names, states, units and icons (translations and icon translations from the server,
  frontend strings bundled from the matching frontend release).
- More-info dialog with controls per domain; lights get brightness, color and color temperature sliders
  (only the ones the light supports), and every entity its last day of history and activity.
- History panel (line charts and timelines, long-term statistics for sensors) and activity panel.
- Home Assistant settings: devices and services (integrations, devices, entities, device pages),
  automations, scenes, scripts, areas, people, repairs, updates, logs, restart and about. Sections that need
  the web interface are left out, as are sidebar panels the app cannot show.
- Entity search, persistent notifications, Assist (text), the user's picture in the sidebar.
- Companion features (their own settings page, like in the official app): notifications over the WebSocket
  push channel (no Firebase needed), device sensors (battery, Wi-Fi, phone state, storage...), home screen
  entity widget.
- Background updates of the widgets and sensors every 15 minutes, by default only while charging (on the
  phone's base): the network and the server are checked first, and a dropped Wi-Fi is reconnected.

## Performance

- Plain Java, no third party libraries; views are created in code (no XML inflation) and most rows are drawn
  on a single canvas view.
- Entity updates use the compressed `subscribe_entities` format and are coalesced; only the cards watching a
  changed entity are refreshed.
- Configs, registries, translations and dashboards are cached on disk so the UI is shown instantly at startup.
- Long lists (entities, devices, activity) are recycled list views; the activity is loaded in time slices and
  WebSocket messages over 3 MB are refused, to stay within the 48 MB heap.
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
