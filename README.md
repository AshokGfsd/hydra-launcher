# HYDRA Launcher: Android project (Kotlin)

A real Android **Home-screen launcher**. The UI is the HYDRA Launcher web interface (bundled in the app, fully offline),
and a small Kotlin layer gives it what a web page can't have: your **actually installed apps**, real launching,
uninstall, app info, battery, voice and backup saving.

- Language: Kotlin, no third-party libraries (Android framework only)
- Min Android 8.0 (API 26) · Target/compile SDK 35
- Package: `com.aura.launcher`

## Build the APK

### Option A: Android Studio (easiest)
1. Install Android Studio (Ladybug or newer).
2. **File → Open** and choose this folder. Let Gradle sync finish.
3. **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. The APK is at `app/build/outputs/apk/debug/app-debug.apk`.

### Option B: command line
Needs JDK 17 and the Android SDK (platform 35). Set `ANDROID_HOME`, then:

```
chmod +x gradlew          # only needed on macOS/Linux, once
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease      # app/build/outputs/apk/release/app-release.apk (debug-signed, installable)
```

### Option C: no tools installed
Push this folder to a GitHub repository. The workflow in `.github/workflows/build-apk.yml` builds the APK;
download it from **Actions → Build APK → Artifacts**.

## Install and use
1. Copy the APK to the phone and open it (allow "install unknown apps" for your file manager or browser).
2. Press **Home**. Android asks which Home app to use: choose **HYDRA Launcher** → **Always**.
3. To go back to your old launcher: **Settings → Apps → Default apps → Home app**.

## What is real on Android, and what is not

| Real (native) | Not included |
|---|---|
| Every installed app, with its real icon, in the drawer, search and Home | Android's own app widgets (the widgets here are the launcher's built-in ones) |
| Tap to launch · App info · Uninstall (Android shows its own confirmation) | Notification badges (needs a notification-listener permission) |
| Drawer, folders, dock, pages, edit mode, themes, clock styles, gestures, AURA, undo, backup | Contacts and audio search (turned off in this build, not faked) |
| Live refresh when apps are installed, updated or removed | System or live wallpapers (you can pick an image from the device) |
| Battery widget, haptics, voice search/AURA via the phone's speech recogniser | Biometric unlock (the lock screen and hidden-apps PIN are launcher-level only) |
| Backup export saved to Downloads, import through the file picker | Icon packs, themed (monochrome) icons |
| Back and Home buttons, keyboard-aware layout, safe areas | Real weather (the widget shows demo data) |

"Remove from Home" only removes the shortcut. "Uninstall" asks Android to remove the app.

## Project map
```
app/src/main/
  AndroidManifest.xml           HOME + LAUNCHER intent filters, package-visibility <queries>
  java/com/aura/launcher/
    MainActivity.kt             WebView host, insets, Back/Home, file picker, speech, package-change refresh
    NativeBridge.kt             the small JavaScript ⇄ Kotlin API (window.AuraNative)
    AppRepository.kt            reads installed apps and renders their icons for the UI
  assets/index.html             the whole launcher UI (HTML/CSS/JS, fonts embedded)
  res/                          theme and adaptive launcher icon
```

## Notes
- The UI runs the same code as the standalone `aura-launcher.html`; the native hooks only switch on when the Kotlin
  bridge is present.
- The release build is signed with the debug key so it installs right away. Make your own keystore before publishing.
- The WebView only loads the bundled page; external links open in the browser.
- This project was written without an Android SDK available, so it has not been compiled yet. If Gradle reports an
  error on first build, it will be small and local; send me the message and I'll fix it.

## HYDRA import branch

Display name changed to HYDRA Launcher. Application ID remains com.aura.launcher; this is a separate app from com.hydra.launcher. Existing repository HYDRA signing secrets are reused in CI. No key material is included. Push to feature/aura-android-import to trigger the build. The Android compilation has not been verified locally.

## 2.1 performance branch

The existing launcher UI and layout storage remain in place. Native Kotlin now provides metadata separately from versioned, on-demand app icon responses. Compressed icon memory is bounded to 4 MiB. A single catalog executor refreshes apps; unchanged catalog and battery updates are skipped. Only nearby pages mount their contents; dock is retained when unchanged; search input and drag previews avoid redundant DOM work. Settings > Others > Performance mode offers Speed, Balanced (default), and Quality. Background activity suspends WebView timers and the orb render loop; foreground restores them. Speed disables live blur and reduces orb updates; Balanced reduces blur and idle particle refresh; Quality retains more visual effects. App color fallback tiles use deterministic colors rather than extracting every icon at startup. Native app icon loading, frame timing and power draw still require physical device measurement. This is not a full native Kotlin UI rewrite. The original Android import branch and permanent signing configuration are unchanged.
