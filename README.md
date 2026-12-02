# HYDRA Launcher — 0.2.0

A premium, local-first Android launcher with the original Neural, Azure and Crimson gradients and the existing three-core HYDRA assistant.

## Install and build

Open the latest successful Android debug APK workflow in GitHub Actions, download the APK artifact, extract it, and install with Android's normal sideload authorization. Select HYDRA as the default Home app in Launcher Settings. Developer Options, ADB and root are not required. To switch back, use Android Settings > Apps > Default apps > Home app.

Local build: JDK 17, Android SDK 35, Gradle 8.9; run `gradle :app:assembleDebug :app:lintDebug`.

## Workspace 0.2

- Finger-following app-page slide with adjacent-page preview, snap and edge resistance.
- Long-press drag reorder, cross-page reorder in Edit mode, and two configurable dock shortcuts.
- Gesture cancellation on release, cancellation, focus/visibility changes, Android pause and Home navigation; app-list refreshes cannot replace an active drag source.
- Theme-matched segmented controls and switches, no native select popup; configurable grid, icon size, labels, cards, favorites, dock, swipe motion and haptics.
- Recent activity grouped by date with app icons, most recent launch time, repeated-launch count, search, empty state and confirmed clear history.
- Local preferences survive WebView reloads; existing workspace keys are preserved.
- Actual installed launchable apps for the current Android user via LauncherApps. Recent activity records launches requested through HYDRA (last 20 records), not system-wide usage.
- Ask HYDRA reuses the local three-theme popover, native speech recognition activity, native TTS and supported local commands. The separate HYDRA AI backend is not connected yet.

## Quality gate

GitHub Actions runs the mobile Chromium regression suite before Android APK compilation and lint. The browser test uses a mock Android bridge and checks swipe, drag/reorder, refresh during drag, shortcut assignment, gesture cancellation, custom settings, persistence, recent activity and responsive bounds.

To run the browser test locally:
```sh
npm install --no-save --package-lock=false playwright@1.51.1
npx playwright install chromium
node tests/workspace.cjs
```

See the current Actions run for verified results. Browser tests do not substitute for physical Android device testing, real microphone/TTS testing or device-specific WebView and gesture validation. No remote backend integration or work-profile support is claimed.
