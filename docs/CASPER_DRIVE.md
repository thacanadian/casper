# Casper Drive — initial prototype

Branch: feature/casper-drive. This branch does not change the default Casper launcher.

## Status
- Native phone Drive Mode: implemented as separate Compose Activity; not compiled or device-tested.
- Launch with ADB: `adb shell am start -n com.casper.ai/.drive.CasperDriveActivity`
- Navigation: Google Maps intent (requires Maps installed).
- Voice: requests existing CasperPresenceService manual wake; microphone permission and service state must be verified.
- Briefing: opens existing Casper MainActivity with EXTRA_OPEN_BRIEFING.
- Music: opens Spotify if installed; not yet integrated with MediaSession playback.
- Browser preview: separate standalone HTML design prototype, not wired to Casper.
- Automatic car detection, Android Auto head-unit UI, steering-wheel voice remapping: NOT implemented.

## Android Auto restrictions
Android Auto does not permit general-purpose apps to replace its launcher/dashboard. Official supported categories include media, navigation, messaging, POI, IoT, and weather, each with specific APIs and quality rules. A general assistant cockpit cannot simply declare itself a navigation or media app. Do not add a CarAppService until an eligible genuine use case is implemented. Wireless projection does not grant extra UI permissions.

Sources:
https://developer.android.com/training/cars
https://developer.android.com/docs/quality-guidelines/car-app-quality

## Testing on Galaxy S24 and 2023 Malibu
1. Build the existing Android project using its Gradle wrapper in Android Studio (SDK 37 configured).
2. Install the debug APK on the S24 and grant microphone permission.
3. Launch the Drive Activity with the ADB command above.
4. While parked, test destination entry, Google Maps handoff, Spotify launch, briefing navigation, and voice session.
5. Connect Android Auto (wired or wireless, depending on vehicle and adapter). Verify Casper audio behavior separately; the custom dashboard is not expected on the car head unit.
6. Record crashes/logcat, permissions, microphone routing, and audio focus behavior.

## Blockers
- No authenticated build runner/Android SDK or physical Galaxy S24/Malibu test in this execution.
- No public hosting configured for the HTML preview.
- No vehicle steering-wheel voice button verification.
- Voice and media interactions require integration tests; app build success has not been established.
- Experimental screen-mirroring tools were deliberately not installed.
