# vercel-cam

**English** | [Русский (README.ru.md)](README.ru.md)

**vercel-cam** is an Android multi-lens camera broadcaster built with Kotlin, Jetpack Compose, and Camera2 that streams live JPEG frames directly to a **free Vercel Hobby (`$0/mo`)** deployment — with no paid media server, no RTMP relay, and no backend setup required.

---

## Key Features

- **Two Broadcast Modes**
  - **Slideshow (`1s – 1h`)**: Configurable interval from `1` second to `3600` seconds (1 hour) via quick presets (`1s, 2s, 3s, 4s, 5s, 10s, 60s, 5m, 15m, 30m, 1h`), slider, or custom numeric input. Ideal for low-bandwidth monitoring and timelapses.
  - **Fast Photo (`1 – 10 fps`)**: Rapid HTTP JPEG burst mode using the Camera2 preview capture template for smoother near-real-time updates.
- **Multi-Lens Camera2 Engine**
  - Probes logical cameras, Android 9+ physical sub-cameras, front cameras, external USB cameras, and **ultra-wide lenses** (including automatic `0.6x` `CONTROL_ZOOM_RATIO` fallback on devices that hide ultra-wide sensors behind the main logical ID, and fixed-focus compatibility for devices like Infinix / MediaTek).
  - Switch between lenses live during a broadcast, toggle flash/torch, mirror the front camera, or trigger an instant manual frame (`Snap Now`).
- **1-Click Deploy & Built-in Vercel Viewer**
  - Deploy the viewer and serverless API directly from the app using a Vercel Personal Access Token, or export a ready-to-upload `vercel-cam-site.zip`.
  - Web viewer includes room code (`CAM01` default), optional PIN protection, automatic light/dark mode (`prefers-color-scheme`), **Save Frame**, **Pause / Resume**, **Fullscreen**, and **EN / RU** toggle.
- **Background Foreground Service**
  - Continues capturing and uploading frames when the app is minimized or the screen is locked, with a persistent notification and one-tap **Stop** action.
- **Bilingual & Adaptive Material 3 UI**
  - English (default) and Russian UI languages.
  - **System / Light / Dark** theme selector saved via Jetpack DataStore, plus adaptive navigation bar / rail layout for phones and tablets.

---

## How It Works

1. The Android app captures JPEG frames via `Camera2` (`Camera2SlideshowEngine`) scaled to your chosen preset (`1080p`, `720p`, `540p`, or `480p`).
2. Frames are uploaded over HTTPS (`POST /api/frame`) to your Vercel project.
3. Any browser opens `https://<your-project>.vercel.app/?room=CAM01` and polls `/api/frame` with sequence tracking (`since=<seq>`) so unchanged frames return lightweight metadata without re-downloading the image.

> **Tip for Multi-Device Viewing on Free Vercel:**
> By default, `/api/frame.js` stores the latest frame in warm serverless memory (zero configuration). Because Vercel may route different devices to different serverless containers, attaching a **free Upstash Redis** database in **Vercel Dashboard → Storage → Create Database → Upstash Redis** ensures frames persist reliably across all instances (2-hour TTL).

---

## Quick Start

### 1. Deploy the Web Viewer to Free Vercel
You have two options right inside the **Vercel** tab of the app:
- **1-Click Deploy**: Create a token at [vercel.com/account/tokens](https://vercel.com/account/tokens), paste it into the app, choose a project name (e.g. `vercel-cam`), and tap **Deploy to My Vercel**.
- **Manual / ZIP Export**: Tap **Download ZIP** (`vercel-cam-site.zip`) and upload/deploy the files (`public/index.html`, `api/frame.js`, `vercel.json`) via GitHub or Vercel CLI (`vercel --prod`).

### 2. Start Broadcasting
1. Open **vercel-cam** on your Android phone and grant **Camera** (and optional **Notifications**) permission.
2. In the **Vercel** tab, verify your `https://...vercel.app` URL (filled automatically after 1-click deploy) and tap **Test /api/frame**.
3. Pick **Slideshow** (`1s–3600s`) or **Fast Photo** (`1–10 fps`), choose image quality, and set a Room Code / optional PIN.
4. Go to **Studio**, select any camera lens (Wide, `0.6x` Ultra-Wide, Tele, Front, USB), and tap **START**.
5. Share or copy the viewer link to watch from any browser.

---

## Free Vercel Quota Notes

Vercel Hobby (`$0/mo`) includes **1,000,000 function invocations** and **10 GB origin transfer** per month:
- **Slideshow (`5s` interval)** with `540p`/`720p` (`~35–70 KB`) easily runs for hours every day within free limits.
- **Fast Photo (`5–10 fps`)** uses invocations faster because each frame is an HTTP request — best for shorter live sessions.

---

## Tech Stack & Project Structure

- **Android**: Kotlin, Jetpack Compose (Material 3), Camera2 API, Coroutines & Flow, Navigation Compose, Jetpack DataStore, OkHttp.
- **Minimum Android Version**: Android 7.0 (API 24) | Target SDK: 36.
- **Serverless Backend**: Node.js CommonJS (`/api/frame.js`) + static HTML/JS viewer (`/public/index.html`) configured for Vercel (`vercel.json`).

```text
app/src/main/java/com/example/
├── MainActivity.kt                  # Edge-to-edge activity & dynamic system/light/dark bars
├── NoteCastApplication.kt           # App container (Camera2 engine, API client, DataStore)
├── camera/
│   ├── CameraInventory.kt           # Multi-lens discovery, physical IDs & 0.6x ultra-wide probe
│   └── Camera2SlideshowEngine.kt    # Camera2 TextureView preview, JPEG capture & torch control
├── data/
│   └── SettingsRepository.kt        # DataStore persistence (mode, interval, theme, language, URL)
├── model/
│   └── Models.kt                    # UI state, lens metadata, quality presets, ThemeMode
├── service/
│   └── BroadcastForegroundService.kt# Camera foreground service with Stop notification action
├── ui/
│   ├── AppStrings.kt                # English & Russian localization + interval formatting
│   ├── NoteCastApp.kt               # Navigation shell, permission gate & adaptive rail/bar
│   ├── StudioViewModel.kt           # Broadcast loop, lens switching, deploy & health checks
│   ├── screens/
│   │   ├── BroadcastStudioScreen.kt # Viewfinder HUD, lens chips, mode toggle & live telemetry
│   │   ├── VercelSetupScreen.kt     # Mode, interval/FPS, theme/language, 1-click deploy & ZIP
│   │   └── CameraDiagnosticsScreen.kt# Detected Camera2 sensors & hardware capabilities list
│   └── theme/                       # Material 3 Light/Dark ColorSchemes, Typography & Shapes
└── vercel/
    ├── VercelApiClient.kt           # Frame upload, API ping & Vercel v13 deployment client
    └── VercelTemplateGenerator.kt   # Built-in Vercel site template & ZIP archive exporter
```

---

## Building from Source

1. Clone the repository:
   ```bash
   git clone https://github.com/<your-username>/vercel-cam.git
   cd vercel-cam
   ```
2. Open the project in **Android Studio** (JDK 11+ / Android SDK 36) or build via Gradle:
   ```bash
   gradle assembleDebug
   ```
3. Run JVM unit tests:
   ```bash
   gradle :app:testDebugUnitTest --tests com.example.NoteCastCoreTests
   ```
