# CASPER Level 4 Roadmap

## Phase 0.1 — Native Core ✅
- CASPER HUD/core UI
- local model interface
- voice in/out
- SQLite memory/activity
- notification capture
- accessibility screen context
- basic Android command router

## Phase 0.2 — Agent + Permission Foundation ✅
- bounded planner/executor loop
- typed tool registry
- action-risk model
- pending confirmation flow
- semantic tap/scroll/type accessibility primitives
- memory search tool

## Phase 0.3 — Voice Presence + Web ✅ foundation / device tuning ongoing
- sherpa-onnx `Hey Casper` / `Casper`
- microphone foreground wake service
- floating CASPER core
- Presence on/off
- on-demand wake-model install
- Brave live web search
- webpage + supported PDF reading
- redirect/private-network safety
- multi-step research with source URLs
- **v0.5: one wake -> multi-turn conversation**
- **v0.5: tap-to-interrupt floating HUD**
- **v0.6: Commander identity integrated into the live reactor + launcher/system marks**
- **v0.6: tuned young-professional TTS selection/delivery + speech-safe formatting**
- **v0.6: Quick Settings manual wake + Talk/Briefing launcher shortcuts**
- remaining: physical-device threshold/false-alarm and Samsung battery/OEM tuning

## Phase 0.4 — Google Brainstem ✅ v0.5 first write layer
- Google AuthorizationClient connection
- Gmail search
- Calendar read
- Drive/Docs/Sheets read
- Contacts read
- **v0.5: Gmail draft/send/reply**
- **v0.5: Calendar create/update/delete**
- **v0.5: CASPER-owned Drive text/Markdown/JSON creation using drive.file**
- **v0.7: Google moved into unified Connections Hub with Connect / upgrade / disconnect UX**
- remaining: durable server/companion refresh path for proactive Google access when mobile access tokens expire
- later: granular Docs/Sheets structured editing instead of generic Drive-file operations

## Phase 0.5 — Work Graph + Connections 🚧 major v0.5/v0.7 slices implemented
- **Monday.com read + confirmation-gated item create/update**
- **GitHub repos/issues/files/workflows + confirmation-gated issue/comment**
- encrypted on-device Work Graph tokens
- **v0.7 unified Connections Hub with searchable provider cards + connection state**
- **v0.7 GitHub browser authorization foundation; manual fine-grained PAT retained as advanced fallback**
- **v0.7 generic secure OAuth relay/handoff protocol for secret-backed providers**
- **v0.7 Monday / Microsoft 365 / Spotify one-tap connection surfaces prepared for private relay provisioning**
- Teams tool module
- Spotify tool module
- Canva where technically viable
- personal file/photo index
- private CASPER OAuth relay deployment + provider app registrations
- durable token refresh / account health broker

## Phase 0.6 — Deep Android Control 🚧 major v0.5/v0.6 slices implemented
- **grounded accessibility screen map**
- **exact tap/swipe gestures**
- **notification priority/search/digest/dismiss**
- **Android RemoteInput direct reply bridge**
- **share sheet / dialer / SMS composer**
- **v0.6 Quick Settings wake entry point**
- **v0.6 launcher Talk/Briefing shortcuts**
- **v0.7 launcher Connections shortcut + always-accessible in-app Hub entry**
- semantic app/screen control retained
- next: clipboard skills
- camera and live visual context
- screenshot/image reasoning
- app-specific action skills

## Phase 0.7 — Settings + Memory 2.0 🚧
- **v0.7 accessible Settings Hub: Overview / Assistant / Voice / Device / AI+Web / Advanced**
- **v0.7 plain-language settings search**
- **v0.7 larger touch targets, clearer grouping, direct Android permission routes, improved connection diagnostics**
- **relevance-first local recall using lexical overlap + permanence + recency + explicit-memory weighting**
- **durable Mission Control**
- local embedding model
- semantic/vector recall
- permanent / working / TTL memory classes
- contradiction detection
- memory consolidation
- project/people/entity graph
- encrypted sensitive memory partition

## Phase 0.8 — Actual Assistant Mode 🚧 functional foundation in v0.5
- **battery-aware WorkManager pulses**
- **notification importance model**
- **Gmail / Calendar / mission signal aggregation**
- **local-model briefing synthesis + deterministic fallback**
- **duplicate insight suppression**
- **high/urgent proactive notifications**
- learned priorities
- monitored conditions with durable criteria
- traffic/location context
- morning/daily briefing profiles
- proactive mission progress checks

## Phase 0.9 — Multi-device CASPER Node
- Windows companion
- encrypted pairing
- same identity/memory across devices
- remote app/terminal/file actions
- clipboard/file handoff
- local LAN mode + secure remote relay
- durable integration/token broker for background agents

## Phase 1.0 — Personal Operating System
- autonomous multi-device execution
- private/local/cloud routing
- strong permission model
- long-horizon projects
- multimodal camera/screen/audio context
- policy-aware credential broker
- evaluation suite for tool correctness, false wake rate, autonomy completion, and unsafe-action prevention
