# CineOne

Native Android camera app built with **Kotlin + Jetpack Compose + Camera2**, combining **Samsung One UI Camera** ergonomics with **mcpro24fps**-style manual video codec and exposure controls.

## Project Highlights
- **Package ID:** `com.cineone.camera`
- **SDK:** `minSdk = 29` (Android 10), `compileSdk = 35`, `targetSdk = 35`
- **UI:** Edge-to-edge pure dark theme (`#000000`), `#FFD600` yellow accent, `#FF3B30` recording red
- **Camera2 Engine:** Dynamic probing of rear/front lenses, hardware encoders (`H.264`, `HEVC`, `AV1`), 10-bit `DynamicRangeProfiles` (`HLG10` / `HDR10`), manual ISO / shutter speed / EV / focus / WB, tap-to-focus, and pinch-to-zoom
- **Diagnostics Panel:** Inside **Settings → Device Camera2 Capabilities** to inspect your Samsung Galaxy M56 5G's exact Camera2 hardware level, encoders, HDR profiles, and manual sensor support
- **Audio:** `MediaActionSound` shutter/start/stop cues and system UI click feedback respecting device ringer mode
- **Storage:** Scoped storage `MediaStore` saving directly to `DCIM/CineOne`

## Build the Debug APK via GitHub Actions (No Local Android Studio Required)

1. Initialize Git and push to a new GitHub repository:
   ```bash
   git init
   git add .
   git commit -m "Initial CineOne Android camera project"
   git branch -M main
   git remote add origin https://github.com/<YOUR_USERNAME>/<YOUR_REPO>.git
   git push -u origin main
   ```

2. Open your repository on GitHub and go to the **Actions** tab.
3. Click the latest **Build CineOne Debug APK** workflow run.
4. Once it finishes, scroll down to **Artifacts** and download **`CineOne-debug-apk`** (extract the `.zip` to get `app-debug.apk`).
5. Copy `app-debug.apk` to your Samsung Galaxy M56 5G and install it.

> You can also trigger a build manually anytime via **Actions → Build CineOne Debug APK → Run workflow**.
