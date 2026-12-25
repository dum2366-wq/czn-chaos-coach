# CZN Chaos Coach

Offline-first native Android Kotlin companion app for **Chaos Zero Nightmare** (`com.example.cznchaoscoach`).

## Key Principles & Privacy
- **Strictly NO `android.permission.INTERNET`** (explicitly removed via `tools:node="remove"`).
- **NO `AccessibilityService`**, auto-tap, root, memory reading, or network proxy.
- **On-demand screen capture only**: 1 tap on **Scan** = 1 single frame captured via `VirtualDisplay` + `ImageReader`, no polling loop.
- **No bundled official game assets**: All icons are imported at runtime into `filesDir/icons/` from a user-supplied `.zip` pack via SAF (`ACTION_OPEN_DOCUMENT`).
- **Lightweight stack**: Kotlin, XML Material 3, `org.json`, `java.util.zip`, and bundled offline ML Kit OCR (`com.google.mlkit:text-recognition:16.0.1`).

## Features
- **Encounter Radar (Tab A)**: On-demand ML Kit OCR + fuzzy matching (`EncounterFuzzyMatcher`) + instant manual search + tag filter chips.
- **Save Data Tracker (Tab B)**: 3 independent Combatant slots with dynamic rules from `rules.json` (default: `Season 2 overhaul (2026-02-04)`).
- **Deck Notes (Tab C)**: Offline cheat sheet from `decks.json` with optional local card/equipment icons (`28dp`) and Combatant avatar (`36dp`).
- **Local Icon Pack Module**: Safe ZIP extraction (`IconPathResolver` + `IconZipImporter`), 2-pass `BitmapFactory` decoding (`<=128x128`), `8 MB` `LruCache`, deterministic monogram fallback.

## Build & Test
```bash
./gradlew testDebugUnitTest assembleDebug
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk`
