# CASPER Android

CASPER is a private personal AI operating system for Android. It is being built as a model-independent, multi-device agent rather than a one-off chatbot.

## v0.3 presence build

CASPER now has a real compiled Android build with the first always-on presence layer:

- Native Kotlin + Jetpack Compose Android application
- Aerospace/HUD-inspired animated CASPER core
- Text conversation + speech recognition + TTS
- LiteRT-LM local model with GPU -> CPU fallback
- Importable `.litertlm` reasoning model
- SQLite messages, memory, notifications, and audit history
- Automatic temporary memory with 14-day expiry
- Notification listener foundation
- Accessibility screen reading plus semantic tap, scroll, text entry, Home/Back/Recents
- Bounded 8-step autonomous agent planner/executor
- Typed tool registry and action-risk permission engine
- Pending confirmation flow for write/sensitive actions
- **Local sherpa-onnx keyword spotting for `Casper` and `Hey Casper`**
- **On-demand wake-model download; the wake model is not bloated into the APK**
- **Microphone foreground presence service**
- **Wake -> acknowledgement -> command listening -> CASPER reasoning/action -> spoken response -> wake listener resumes**
- **Floating circular CASPER HUD overlay when overlay permission is granted**
- arm64-only private build target to avoid shipping unused emulator/native ABIs
- GitHub Actions debug APK build

## Security model

CASPER owns permissions; the LLM does not. Read-only and low-risk operations can execute automatically. Mutating or sensitive actions require explicit confirmation in the current build. Destructive actions stay confirmation-gated. Financial write actions are disabled by design for now.

The wake-word detector processes microphone audio locally. The heavier command recognizer currently prefers Android's on-device recognizer when available; this will later be replaced/supplemented by CASPER's own local ASR so the complete voice path can operate offline.

## Next

- tune wake-word recall/false alarms on the physical phone
- add a real research/web gateway with source objects and citations
- improve voice barge-in and conversational turn-taking
- add Google OAuth and Gmail/Calendar/Drive/Contacts tools
- add an explicit wake/presence toggle and battery diagnostics

See `docs/ARCHITECTURE.md`, `docs/PRESENCE.md`, and `docs/ROADMAP.md`.
