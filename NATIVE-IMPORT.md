# Native HYDRA Launcher import

This branch is reserved for the renamed native Android project. Upload the exact file `HYDRA-Launcher-Android.zip` to the root of this branch (do not unpack it). The workflow `HYDRA Launcher Native Android APK` checks its SHA-256, extracts the source into an isolated directory, builds with Gradle 8.10.2 and Java 17, signs using the existing repository secrets, checks the APK identity and permission manifest, and uploads `hydra-launcher-android-debug`.

Expected archive SHA-256: `bcd640b0e3c6c3d58a7d33a8895ba1e7f852e15ac7d9c92e24822b5ace191960`.

Until the archive is committed, no native APK is built. The older inherited app sources are deliberately not used by this workflow. The package remains `com.aura.launcher` and the display name is `HYDRA Launcher`. This is separate from the older `com.hydra.launcher` app. No change to main or the previous AURA reference branch.
