# HYDRA Launcher — 0.1.0 starter

Premium Android Home launcher using the existing Core Studio local HTML/CSS/Canvas/WebGL UI with a Kotlin bridge. Neural (teal) is the default. Azure and Crimson change the theme. No Developer Options, root or ADB needed for ordinary installation and operation.

## Build

- Create a GitHub repository named `hydra-launcher` and upload the contents of this folder, including `.github/workflows/android.yml`, to its root.
- Open Actions > Android debug APK > Run workflow (or push to trigger the build). Download the APK artifact if the workflow succeeds; extract the ZIP and install the APK using Android's normal sideload authorization.
- Open HYDRA Launcher and select Set as default home. You can return to your old launcher under Settings > Apps > Default apps > Home app.
- Local build with JDK 17, Android SDK 35, Gradle 8.9: `gradle :app:assembleDebug :app:lintDebug`. This starter does not include a Gradle wrapper binary.

## Scope

- Actual Home intent registration and user-authorized default home role request.
- Installed launchable apps for the current Android user using LauncherApps, with icon rendering and search; explicit app launch. No work-profile/private-space support yet.
- Recent activity is the last 20 app launches requested through HYDRA, not the system-wide task switcher.
- Ask HYDRA opens the existing three-core popover. Theme preference is stored in WebView local storage.
- Android speech recognition activity where available, and native TextToSpeech if initialized. This is tap-to-talk with system recognition UI, not continuous listening. Native command router supports exact installed app names (e.g. Open YouTube), time and theme commands. Unknown commands get an explicit local-mode response.
- No external web content inside the privileged WebView. Network loads disabled. App actions resolve only against installed launchable activities. No simulated numerical system metrics in the HUD.

## Verification and limitations

Browser HTML JavaScript syntax check and Chromium interaction tests passed for home, applications/recent panels, three theme changes, and simulated native bridge callback paths. Browser navigation was restricted, so tests loaded the HTML directly; persistence across Android restarts was not tested. WebGL performance on real devices was not tested. No Android SDK/Gradle was available in this environment; Kotlin/Android compilation, lint, Home role selection, real device launches, insets, microphone and TTS still need validation via CI and physical devices. The GitHub Actions workflow is provided, not executed. No APK or published release yet.

## Next milestone

Audit the existing HYDRA assistant repository and connect the shared native service/orchestrator with authenticated, encrypted transport. Current project is a separate local-first starter; it does not yet launch an independently installed HYDRA assistant app or connect to the existing Ollama server. Replace local commands with validated shared actions, add real audio-level animation, then add favorites, widgets, gestures, settings, work profiles, accessibility with explicit consent, and instrumented tests.
