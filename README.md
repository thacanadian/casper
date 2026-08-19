# CASPER Android

CASPER is a private personal AI operating system for Android. It is being built as a model-independent, multi-device agent rather than a one-off chatbot.

## v0.2 foundation

- Native Kotlin + Jetpack Compose Android application
- Aerospace/HUD-inspired animated CASPER core
- Text conversation loop + Android speech recognition + TTS
- LiteRT-LM local model with GPU -> CPU fallback
- Importable `.litertlm` model
- SQLite messages, memory, notifications, and audit history
- Automatic temporary memory with 14-day expiry
- Notification listener foundation
- Accessibility screen reading plus semantic tap, scroll, text entry, Home/Back/Recents
- Bounded 8-step autonomous agent planner/executor
- Typed tool registry
- Action-risk permission engine
- Pending confirmation flow for write/sensitive actions
- Initial tools for apps, navigation, alarms, notifications, screen control, and memory
- GitHub Actions debug APK build

## Security model

CASPER owns permissions; the LLM does not. Read-only and low-risk operations can execute automatically. Mutating or sensitive actions require explicit confirmation in the current build. Destructive actions stay confirmation-gated. Financial write actions are disabled by design for now.

## Next

The next layer is presence + research: dedicated low-power `Casper` / `Hey Casper` keyword spotting, floating core overlay, a real web-search/research gateway, citations, and then Google OAuth/connectors.

See `docs/ARCHITECTURE.md` and `docs/ROADMAP.md`.
