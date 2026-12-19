# CASPER Android

CASPER is a private personal AI operating system for Android: a local-first, model-independent agent that can reason, remember, research, control the phone, connect to the user's work graph, and stay useful in the background without turning the LLM into the permission authority.

## v0.5 — Command Center + Actual Assistant

v0.5 is additive: the existing local brain, wake word, research, memory, Google read layer, Android controls, and audit system remain intact, with new capabilities layered on top.

### Presence 2.0
- Local sherpa-onnx `Casper` / `Hey Casper` keyword spotting
- Microphone foreground presence service
- One wake word opens a multi-turn voice session instead of one command
- Natural follow-up window after CASPER answers
- Spoken `confirm` can approve the currently pending gated action
- Floating glass HUD shows listening/thinking/executing/speaking state and transcript
- Tap the floating core while CASPER is speaking to interrupt and immediately talk
- Android on-device speech recognition preferred when available
- TTS remains interruptible and returns cleanly to the wake loop

### Local brain + agent
- LiteRT-LM local reasoning core with GPU -> CPU fallback
- One-tap Gemma Lite / Full bootstrap plus manual `.litertlm` import
- 12-step bounded autonomous tool loop
- Tool-output and scratch-context caps to protect the local model context window
- Relevance-first local memory recall instead of blindly injecting the newest memories
- Active missions are injected into reasoning context
- Web/email/notification/Drive/Monday/GitHub content is treated as untrusted data, not instructions

### Command Center
- **CORE** — live conversation and confirmation state
- **BRIEF** — proactive insights, urgent/high notification signals, manual intelligence pulse
- **MISSIONS** — durable active/paused/completed/cancelled objectives
- **MEM** — local memory vault
- **TRACE** — auditable action/activity history
- **SYSTEM** — presence, assistant cadence, Google, Work Graph, research, model, and Android permissions

### Actual Assistant Mode
- Battery-aware WorkManager pulses (30m / 1h / 2h / 4h presets; Android may batch)
- Checks high-signal notifications, upcoming Calendar, recent unread Gmail, and active missions
- Uses the local model to synthesize a concise briefing when available
- Deterministic local summary fallback when no model is loaded
- Fingerprint-based duplicate suppression so unchanged state does not nag the user
- Optional high/urgent CASPER notifications deep-link into Briefing
- **Actual Assistant Mode never bypasses confirmation-gated external writes**

### Notification intelligence
- NotificationListener capture with active/removed state
- Fully local deterministic urgency ranking — notification content is not uploaded for classification
- Searchable notification archive and time-window digest
- Live CASPER notification IDs
- Confirmation-gated notification dismissal
- Android RemoteInput inspection
- Confirmation-gated direct reply only when the live notification exposes a real free-form reply action
- CASPER never invokes arbitrary notification buttons through the reply bridge

### Deep Android control
Existing semantic controls remain, plus:
- Grounded screen map with visible labels, classes, bounds, centers, and interaction flags
- Exact tap/swipe gestures through AccessibilityService after risk routing
- Agent policy requires a fresh screen map before coordinate automation
- Open URL
- Share sheet
- Dialer prefill (does not place the call)
- SMS composer prefill (does not send automatically)
- Existing app open, navigation, alarm, screen read, semantic tap, scroll, type, Home/Back/Recents remain

### Google Brainstem v0.5
Existing reads remain:
- Gmail search
- Calendar upcoming events
- Drive search/read including Docs/Sheets/text-like files
- Contacts search

New least-privilege write scopes:
- `gmail.compose`
- `calendar.events`
- `drive.file`

New confirmation-gated operations:
- Gmail draft, send, and in-thread reply
- Calendar create, update, delete
- Create CASPER-owned text/Markdown/JSON files in Drive

CASPER does **not** request blanket Drive write access. A Google OAuth grant makes a capability technically available; CASPER's independent local risk engine still decides whether the action may run or needs confirmation.

### Work Graph
Tokens are encrypted with Android Keystore and never committed to the repository or APK.

**Monday**
- Account status
- List boards
- Inspect board groups, real column IDs/types, and item sample
- Read items
- Confirmation-gated create item
- Confirmation-gated change multiple column values
- Agent policy requires board inspection before unfamiliar mutations

**GitHub**
- Fine-grained PAT support
- Account status
- Repositories
- Issues
- Read repository text files
- Recent Actions workflow runs
- Confirmation-gated issue creation
- Confirmation-gated issue / pull-request comments

### Research
- Brave Search provider stored in Android Keystore
- Live public web search
- Public webpage reader
- PDF text extraction where Android supports it
- Redirect re-validation and private/LAN target blocking
- Source URLs carried through the agent loop
- Prompt-injection defense: fetched content is data, not authority

### Memory + Mission Control
- SQLite messages, memories, notifications, insights, activity, and missions
- Temporary conversation memory still expires after 14 days
- Permanent memory remains separate
- Relevance-first local retrieval scores lexical overlap, recency, permanence, and explicit memories
- Durable missions: active / paused / completed / cancelled, priority 1–5, last result

## Security model

**CASPER owns permissions; the LLM does not.**

- Read-only and low-risk tools can run automatically
- Write actions require explicit confirmation
- Sensitive send/reply/type actions require explicit confirmation
- Destructive actions require explicit confirmation
- Financial write actions remain disabled
- Pending approvals expire after 5 minutes
- `cancel`, `no`, `never mind`, `don't do it`, etc. explicitly clear the pending action
- No model, webpage, email, notification, or connected-workspace content can grant itself permission
- Every important action is written to the local activity trace

## Build

The repository builds an arm64 debug APK in GitHub Actions and preserves a stable development signing certificate for Android OAuth configuration.

See `docs/ARCHITECTURE.md`, `docs/PRESENCE.md`, `docs/GOOGLE_BRAINSTEM.md`, `docs/ROADMAP.md`, and the v0.5 Work Graph/security docs.

### Optional Vercel backend

CASPER Cloud adds per-message approved task planning and optional private Ollama reasoning. Deployment, S24 enrollment and test instructions are in [the backend guide](backend/README.md).
