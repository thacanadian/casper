# CASPER Android v0.1

CASPER is a private personal AI operating system for Android. This repository is the first native foundation, intentionally designed to grow into a multi-device agent rather than a one-off chatbot.

## What already exists in this scaffold

- Native Kotlin + Jetpack Compose Android application
- Animated aerospace/HUD-inspired CASPER core
- Text conversation loop
- Android on-device SpeechRecognizer integration
- Android TextToSpeech responses
- LiteRT-LM 0.16.1 integration with GPU -> CPU fallback
- Importable `.litertlm` local model rather than bloating the APK
- Persistent SQLite message, memory, notification, and activity stores
- Automatic temporary memory with 14-day expiry
- Explicit permanent-memory phrases such as `remember this` / `never forget`
- NotificationListenerService foundation
- AccessibilityService foundation for screen context and device control
- Android command router with initial commands:
  - `open Gmail`
  - `open Spotify`
  - `open Calendar`
  - `open Drive`
  - `open GitHub`
  - `open Teams`
  - `open Monday`
  - `go home`
  - `go back`
  - `recent apps`
  - `what's on my screen`
  - `show notifications`
  - `navigate to ...`
  - `set alarm for 7:30 AM`
- Actual Assistant Mode setting
- Voice reply toggle
- Model manager
- Activity/audit screen
- Memory screen
- Permission launchers for notification access, accessibility, and overlays
- GitHub Actions APK build workflow

## Current boundaries

v0.1 is the architecture foundation, not the finished Level 4 assistant. In particular:

- Wake-word detection is not wired yet. Android's normal SpeechRecognizer is not suitable for always-on listening. CASPER will use a dedicated low-power keyword spotter in the next voice phase.
- Web research and connected accounts are not wired yet.
- Accessibility control currently supports global navigation and screen-text retrieval. Fine-grained tapping, scrolling, form filling, and app-specific skills come next.
- A compatible `.litertlm` model must be imported manually in Settings.
- Automatic semantic memory and embeddings are not implemented yet.
- Cross-device sync/node control is not implemented yet.

## Build

Current project versions:

- compileSdk/targetSdk: 37
- Android Gradle Plugin: 9.3.0
- Gradle: 9.5.0
- Kotlin: 2.3.21
- Compose BOM: 2026.06.01
- LiteRT-LM: 0.16.1

Open the folder in a current Android Studio installation and sync Gradle, or push it to GitHub and use the included Actions workflow to produce `app-debug.apk`.

## First-run setup

1. Install the debug APK.
2. Open CASPER.
3. Grant microphone permission.
4. Open Settings inside CASPER.
5. Enable Notification Intelligence if desired.
6. Enable CASPER Device Control accessibility service if desired.
7. Import a compatible `.litertlm` local model.
8. Return to CORE and talk to CASPER.

## Security philosophy

CASPER separates reasoning from permissions. Sensitive system capabilities are opt-in Android services, external account credentials will use OAuth, and every action should be auditable. Future destructive or financial actions will sit behind explicit confirmation/allowlists.
