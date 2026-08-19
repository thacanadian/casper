# CASPER Presence

CASPER Presence is the always-available voice layer for the Android node.

## Flow

1. The user enables **CASPER Presence**.
2. Android runs `CasperPresenceService` as a microphone foreground service.
3. A small sherpa-onnx keyword spotter processes 16 kHz mono audio locally.
4. The keyword model listens for **Casper** and **Hey Casper** only.
5. When a wake phrase is detected, the low-power keyword loop stops.
6. CASPER shows the floating core if overlay permission is enabled.
7. CASPER acknowledges with a short natural response such as “Yes?” or “What’s up?”.
8. Android speech recognition captures the command, preferring the on-device recognizer when available.
9. `CasperRuntime` sends the objective through the agent, permission, memory, and tool layers.
10. CASPER speaks the result.
11. The floating core disappears and local wake-word listening resumes.

The local keyword detector and the reasoning model are separate. A wake-word event does not send the continuous microphone stream to the CASPER LLM.

## Wake model

The APK does not bundle a large keyword model. On first Presence start, `WakeWordModelManager` downloads the official sherpa-onnx English/Chinese Zipformer KWS archive and extracts only the files CASPER needs:

- int8 chunk-8 encoder
- decoder
- int8 joiner
- token table

CASPER writes its own keyword file for `CASPER` and `HEY_CASPER`.

The first physical-device tuning pass must measure:

- false activations in a quiet room
- false activations with TV/music/conversation
- detection from 1 m, 2 m, and across a room
- detection with phone in pocket
- detection while driving
- battery use over several hours
- Samsung background-process behavior

Keyword score/threshold values are deliberately exposed in code so they can be tuned from actual S24 results rather than guessed.

## Permissions

Presence needs:

- microphone permission
- foreground-service microphone permission
- notifications for the persistent service indicator on modern Android

Overlay permission is optional. Without it, wake-word and voice operation can still run; CASPER simply will not display the floating circular core over other apps.

Accessibility permission is separate and only needed when CASPER is asked to understand or control other app interfaces.

Camera permission is unrelated to Presence and is not used by the background wake listener.

## User control

**Settings → CASPER Presence** is the master switch.

Enabled:
- CASPER can listen locally for the wake phrase while the foreground service is running.

Disabled:
- the foreground microphone service stops.
- reopening CASPER does not restart Presence until the setting is enabled again.

Android also exposes a Stop action from CASPER's foreground notification for the current service session.

## Privacy boundary

The keyword detector is local. The current command transcription stage prefers Android's on-device speech recognizer but can fall back to the platform recognizer depending on device support. A future phase will move command ASR into CASPER's own local speech stack so the entire wake + transcription pipeline can operate independently of platform/cloud speech services.

## Known v0.3 limitations

- Physical wake-word quality is not yet validated; CI only proves the Android code compiles.
- Full conversational barge-in is not implemented yet.
- CASPER does not yet keep an open multi-turn voice session after every answer; it returns to wake listening.
- Screen-off/OEM battery behavior needs real-device testing.
- The floating core is currently a compact HUD overlay, not yet the full interactive radial command surface.
