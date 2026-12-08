# QuestLink 0.3.0

Two native Android apps for using an Android phone from a floating panel on Meta Quest over local Wi-Fi. Built for a Galaxy S25 and Quest 2; see [TEST_REPORT.md](TEST_REPORT.md) for the exact tested environments and remaining hardware checks.

Download the development APKs from [GitHub Releases](https://github.com/Dyno3862/questlink/releases). Install both apps from the same release.

## Install and connect

The installable debug APKs are in `artifacts/`:

- `QuestLink-Phone.apk` — install on the Galaxy S25.
- `QuestLink-Quest.apk` — sideload onto Quest 2 with ADB or your usual Quest developer tooling. Launch **QuestLink** from the headset's Unknown Sources library.

For ADB installation, enable developer mode/USB debugging and authorize this computer on each device. Run `adb devices -l` to find the two serials, then:

```powershell
adb -s PHONE_SERIAL install -r artifacts/QuestLink-Phone.apk
adb -s QUEST_SERIAL install -r artifacts/QuestLink-Quest.apk
```

1. Put both devices on the same Wi-Fi network. Avoid guest networks with client isolation.
2. Open **QuestLink Phone**. For remote control, tap **Enable remote control**, read the disclosure, and enable **QuestLink remote control** in Android Accessibility settings. You can leave it disabled for view-only use. On Samsung, a sideloaded app may require you to explicitly allow restricted settings from its App info page first.
3. Choose **Share phone audio** if wanted. Keep QuestLink Phone open and the phone unlocked.
4. On Quest, tap **Search Wi-Fi** and select your phone. Compare the six-digit code on both screens, then tap **Codes match** on **both devices**. Only after both confirmations does the phone ask for Android screen-capture consent. Approve **entire screen** sharing. Devices are remembered automatically. Android labels playback-capture permission as microphone/record audio; QuestLink captures permitted app playback only.
5. Point and click to tap; hold and drag to swipe; hold still to long-press. Use **Scroll down/up**, a mouse wheel, or supported joystick/DPAD events to scroll. **Zoom +/−** sends a two-finger pinch. **Two-finger drag** makes one controller drag act as two fingers. Native multi-pointer input preserves up to five paths when the shell supplies those events. Use **Mute audio**, **Back**, **Home**, and **Recents** as needed. **Type text** replaces the focused editable phone field's contents; password fields are excluded.
6. Tap **Stop sharing** on the phone or in its notification to end the session. Locking the phone also stops sharing. Starting again creates a fresh key.

**Quick reconnect:** open QuestLink Phone, then choose **Saved phones → your phone → Reconnect** on Quest, or select it in **Search Wi-Fi**. No new code is needed. Android still requires consent for every new capture session. Keep the phone unlocked. Discovery refreshes a saved address; the last address and manual editing remain available as fallbacks.

**Manual address fallback:** enter the phone's Wi-Fi IPv4 address and leave the optional key blank to compare codes. The headset requests a text keyboard and also has a dedicated **.** button. The optional 20-character key supports the older manual flow after starting capture on the phone; its checkbox controls remembering that manual pairing.

**In-app updates:** tap **Updates** on Quest or **Check for updates** on the phone. The apps check this public GitHub repository for the newest numbered release, including development prereleases. Approve downloading, allow installs from QuestLink if Android requests it, then confirm Android's installer. The updater verifies download size/checksum, app package, increasing version code and the installed signing certificate. Saved devices are preserved. Install 0.3.0 manually on both devices once to get the updater; older versions do not contain it. Quest OS must expose the standard Android install-permission screen and installer; otherwise sideload the APK using developer tools.

**Forget devices:** use **Saved headsets** on the phone to revoke a headset, disconnect it, and rotate the current pairing key. Use **Saved phones → your phone → Forget phone** on Quest to remove its local entry. Forgetting locally on Quest does not remove the phone's record; revoke there too if needed. Each app remembers up to 16 counterparts.

The PC is needed only for development/installation. Normal use is directly between phone and headset over Wi-Fi. USB debugging is not used for normal screen sharing or remote control.

## Behavior and boundaries

- Floating Android panel, resizable by the Quest shell; no immersive OpenXR scene or passthrough permissions.
- JPEG video up to 10 frames/second and 1280 pixels on the longest edge. This initial implementation is for ordinary phone interaction, not high-frame-rate games.
- Portrait and landscape capture resize without requesting another capture token. Gesture coordinates exclude the panel's letterboxing; stale gestures after a rotation are rejected.
- One paired viewer at a time. The viewer disconnects when backgrounded and reconnects only when you choose to connect again.
- Playback audio is encrypted 48 kHz stereo PCM16, about 1.54 Mbps before framing. Bounded queues drop old audio during stalls. There is no tight audio/video synchronization or codec adaptation yet. Apps can opt out of playback capture; protected audio, calls and microphone audio are not forwarded. Decline audio permission for screen-only sharing.
- Gestures replay when released, up to two seconds per gesture. Paths preserve pointer start times, with up to five fingers and 64 sampled points each. This supports taps, scrolling, pinching and dragging; continuous game-style input is not supported. Controller events depend on the Quest shell, so explicit pinch/two-finger controls are provided.
- Clipboard sync, file transfer, microphone forwarding and internet relaying are not implemented.
- Android-protected windows/DRM content remain black. There is no root, ADB control channel, lock-screen bypass, or protected-content workaround.
- Keep the phone awake and unlocked. Android's capture restrictions and phone power management still apply. Wi-Fi performance and headset controller behavior require testing on the actual S25/Quest 2.
- Android may disable the Accessibility service after an explicit force-stop. Saved pairing still reconnects in view-only mode; re-enable **QuestLink remote control** in phone settings to restore control.
- This is a sideloadable development build, not an app-store release.

## Build

Requires JDK 17, Android SDK platform 35, build-tools 35.0.0 and platform-tools. The checked-in Gradle wrapper uses Gradle 8.11.1 and Android Gradle Plugin 8.9.2. Set `JAVA_HOME` and `ANDROID_HOME`, or set `sdk.dir` in an untracked `local.properties`.

```powershell
.\gradlew.bat :core:test :phone:assembleDebug :quest:assembleDebug :phone:lintDebug :quest:lintDebug
# Or build and copy the APKs into artifacts:
.\scripts\build.ps1
```

The local tools installed for this development session are under `.tools/` (JDK/Gradle) and `C:/Users/jonah/qltools/sdk` (Android SDK). `scripts/build.ps1` detects these as fallbacks. They are not included in the source archive.

Modules:

| Module | Purpose |
| --- | --- |
| `phone` | Consent UI, MediaProjection foreground service, ImageReader capture, AccessibilityService input |
| `quest` | Native Quest panel, pairing UI, bitmap renderer, input coordinate mapping |
| `core` | Authenticated transport, audio and multi-pointer packets, aspect-fit mapping; JVM tests |
| `common` | Android Keystore pairing vault, Wi-Fi discovery and verified GitHub updater |
| `fixture` | Separate emulator-only UI test app; never included inside either delivered APK |

## Developer tests

JVM tests exercise bidirectional streaming, saved/revoked credentials, wrong keys, tampering/replay, audio format bounds, multi-pointer paths, input validation, Unicode and letterbox mapping.

The current integration suite drives the **actual APKs** on an Android 16 emulator and **Meta Spatial Simulator**. Emulator 36.5+ supports shared Wi-Fi between instances: use two distinct `wlan0` addresses and no ADB TCP forwards.

```powershell
.\gradlew.bat :fixture:assembleDebug :quest:assembleDebugAndroidTest
python scripts/wifi_smoke.py --phone emulator-5558 --quest emulator-5554 --adb "$env:ANDROID_HOME/platform-tools/adb.exe"
adb -s emulator-5554 install -r quest/build/outputs/apk/androidTest/debug/quest-debug-androidTest.apk
adb -s emulator-5554 shell am instrument -w dev.questlink.quest.test/dev.questlink.quest.DeveloperTests
# IPv4 keyboard and period-button checks:
.\gradlew.bat :quest:assembleDebugAndroidTest '-PtestRunner=dev.questlink.quest.AddressEntryTests'
adb -s emulator-5554 install -r quest/build/outputs/apk/androidTest/debug/quest-debug-androidTest.apk
adb -s emulator-5554 shell am instrument -w dev.questlink.quest.test/dev.questlink.quest.AddressEntryTests
```

Use disposable emulators: `wifi_smoke.py` clears both apps' data and changes test permissions/settings. It refuses physical-device serials, checks matching codes and refusals, capture consent, remote taps, saved reconnect and lock revocation. Native instrumentation covers multi-pointer input, wheel scrolling, audio playback/mute, encrypted storage and mDNS. `UpdateTests` validates newer/same-version, package, signer and malformed-APK decisions using isolated test fixtures.

The older `device_smoke.py`, `features_smoke.py`, `api36_smoke.py` and audio probe scripts document the 0.2 test baseline. Their PC-forwarded connection setup is historical; use the direct Wi-Fi suite for 0.3.

Meta's [Spatial Simulator](https://developers.meta.com/vr/documentation/android-apps/spatial-sim-overview/) runs Android panel apps. [Meta XR Simulator](https://developers.meta.com/vr/documentation/native/xrsim-intro/) is the separate OpenXR runtime for immersive apps and does not execute these panel APKs.

## Protocol and privacy

Wi-Fi mDNS discovers phones; TCP port **42874** handles code pairing and capture readiness, and **42875** carries encrypted media/control. Both use the actual Wi-Fi interface. Screen content never goes through a cloud service. Only user-initiated update checks/downloads contact GitHub.

New pairing uses ephemeral P-256 ECDH with commit/reveal, a transcript-derived six-digit comparison code and encrypted confirmation messages. Both users must confirm before persistent credentials are issued or capture is requested. The displayed code is not used as a password. New pairings are saved automatically.

For the older manual-key fallback, a new cryptographically random 20-character key (100 bits from a 32-symbol alphabet) is generated for each sharing session and held only in memory. Remembered pairs receive a unique credential ID and independent 40-character secret (200 bits) inside the authenticated encrypted connection. Those secrets and saved device details are encrypted at rest using a non-exportable AES-256 Android Keystore key. Pairing preferences are excluded from backup/device transfer. Reinstalling or clearing app data requires pairing again.

The v2 handshake binds the credential ID to key derivation and uses fresh 32-byte nonces and mutual HMAC-SHA256 proofs. Direction-specific keys encrypt framed packets with AES-256-GCM and monotonically increasing nonce counters. Replay, altered ciphertext and invalid packet sizes fail closed. A slow peer cannot accumulate an unbounded video queue: only the newest captured frame is retained. Handshake/read timeouts close stalled connections. The phone accepts no input until the peer authenticates and capture is active. Discovery advertises only a public device identity and does not replace authentication.

This small custom protocol has automated checks but has not had an independent security audit, and the saved-credential streaming transport does not provide forward secrecy if its secret is later disclosed. Use a trusted local network and do not share the pairing key. A production version should use a reviewed pairing/transport protocol and receive a security review.

The accessibility service only acts on explicit remote commands. It does not log accessibility events. Android's standard [MediaProjection consent rules](https://developer.android.com/media/grow/media-projection) govern capture, and the standard [AccessibilityService APIs](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) perform remote gestures and navigation.

Android's [playback-capture rules](https://developer.android.com/media/platform/av-capture) determine which apps can share audio.
