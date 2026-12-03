# HYDRA Launcher — 0.5.1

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

## Permanent APK update signing (0.3.1 onward)

The previous CI used a fresh default Android debug certificate on ephemeral runners. This could prevent in-place upgrades. All distributed debug APKs now require the same dedicated PKCS12 signing key (alias `hydra-launcher`) stored only in GitHub Actions repository secrets:

- `HYDRA_KEYSTORE_BASE64`: base64-encoded private PKCS12 keystore.
- `HYDRA_KEYSTORE_PASSWORD`: its password.

Configure these once under Settings > Secrets and variables > Actions > New repository secret. Keep an encrypted offline backup. Never commit or print either secret. Do not rotate the key casually. CI fails closed if the secrets are missing, the certificate differs from the pinned fingerprint, or the APK signature or package identity cannot be verified. Local debug builds without the signing environment variables are for development only and cannot be installed over the permanently signed APK.

Package: `com.hydra.launcher`. Certificate SHA-256: `fc481abd57eab9f8caf9aeca6ead9d1475456bfde5ea4c53c2462f24a26ed7f7`.

An older APK signed with an unrelated key cannot be updated in place using this new key; Android enforces certificate continuity. If its original signing key was not preserved, switch to the system launcher and uninstall the old build once before installing 0.3.1. Uninstallation may erase HYDRA preferences and history. Subsequent versions must retain the same signing key, package name and nondecreasing version code. Increment versionCode for releases.

The current artifact remains a development/debug APK; this is not a Play Store production release.

## Desktop 0.4 release

Long press the clock, blank desktop area or an app to enter editing. The bottom toolbar opens wallpaper, clock/native widgets, themes and settings. Multi-select to group apps into folders or move groups. The original three gradients and assistant selection are retained. Settings are categorized and include clock styles, colors, adaptive grid, icon shape/scale, page effects, gestures, search scopes, hidden apps, layout locking, and local JSON export/import.

Contacts and audio search require separate user permission. Gallery wallpaper is copied into app-private storage. Notification-count badges and the notification listener have been removed from the app to minimize sensitive access. Widgets are hosted on a dedicated native dashboard, not embedded or resizable inside the WebView desktop grid. Zero screen is an optional favorites/recent panel accessed by swiping right from the first page.

Current limitations: native widget placement on the main grid, arbitrary empty-cell desktop layout, full external AI backend integration, and device-specific animation/permissions testing are not completed. Backup JSON contains launcher preferences, not media, widget-host IDs, or private content. The existing signing key, package ID and versionCode 6 are used; permanently signed 0.3.1 installations can upgrade normally if Android accepts the verified signer.

## 0.4.1 permission minimization

The notification listener implementation, manifest service, JavaScript bridge and badge controls have been removed entirely. Internet-distributed builds do not need access to other apps' notifications. The packaged manifest is checked in CI for notification listener, accessibility and SMS capabilities. Keep Play Protect enabled; if the revised APK is still flagged, use Google's developer appeal process. The package and original signing certificate are unchanged. Contact/audio search remains opt-in and uses ordinary Android runtime permissions.

## 0.5 desktop grid

Pages now retain independent cell assignments and empty space. Edit mode page dots include add/remove empty-page controls; apps can be dragged into blank cells and moved between pages. Widget picker uses the existing native widget host registry and displays actual Android host views on the selected desktop page when normal mode is active. Widgets use provider minimum size, auto-place in available contiguous space, and can be moved or removed through edit mode. Native widget touch and placement require physical device verification. Signing key and package ID are unchanged; no notification listener capability is reintroduced.

## Widget polish 0.5.1

The picker uses searchable provider preview cards and a saved-instance tab. Widgets have native live previews in desktop edit mode and pointer-driven cell movement and resizing, with collision checks and cancellation. Provider metadata controls supported resize axes and minimum/maximum dimensions, with legacy widget metadata refreshed on resume. Android host views are reused and widget size options are updated only when committed size changes. Widget content is not captured, exported or transmitted. Native views are hidden during drag/page animations, while an outline indicates proposed geometry. Physical Android widget behavior still needs device validation.
