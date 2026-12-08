# QuestLink 0.3.0 test report

Test date: December 8, 2026 (America/New_York).

## Current validation

- **25 JVM tests passed**, including code agreement, confirmation on both devices, rejection on either device, timeout with only one confirmation, commitment validation and release-version ordering, plus existing encrypted transport/input tests.
- **11 direct Wi-Fi integration checks passed** on Android 16 and Meta Spatial Simulator: discovery before capture, matching displayed codes, rejection on each device, one confirmation insufficient, both confirmations leading to Android consent, no capture before consent, encrypted sharing, remote tap, saved reconnect, cancelled renewed consent, lock revocation and no runtime crashes (related assertions grouped in 11 checks).
- Phone and Meta instances used separate Wi-Fi addresses, **10.0.2.18** and **10.0.2.17**, with **no ADB TCP forwarding**. This exercises networking between separate virtual devices, unlike the 0.2 PC-forwarded baseline. It does not reproduce a physical router or headset radio.
- **8 native Android checks passed** on Meta: multi-pointer paths/timing, retouched pointer IDs, two-finger fallback, cancellation/rotation, wheel scrolling, 48 kHz stereo playback/mute, Keystore persistence/revocation and mDNS.
- **IPv4 entry passed** on Meta: text/URI keyboard requested; IPv4 entered through InputConnection and the explicit period button; cursor insertion, selection replacement and missing selection handled.
- **Update archive validation passed**: accepts a newer same-package/same-signer APK; rejects wrong package, different signer, same version and malformed APK. Tests use an isolated alternate signing key that is not distributed.
- Both APKs build and Android lint reports zero errors. Delivered APKs use the existing development signing identity, version **0.3.0 / code 4**.

## Behavior changes

The phone listens for pairing before screen capture starts and advertises its actual Wi-Fi address. Quest explicitly uses Wi-Fi sockets. Both screens display the same six-digit code and require confirmation before exchanging remembered credentials. Android's capture prompt remains required. Quest waits for the streaming listener to be ready before connecting, and failures give actionable Wi-Fi messages instead of just `ConnectException`. The phone setup screen stays awake.

The GitHub repository is public. Both apps check releases, download the matching APK, verify size, SHA-256, package, increasing version code and signing certificate, and open Android's installer. System install permission and final user confirmation remain required. **Post-publication update installation passed on both simulators.** Test clients containing the new updater, temporarily versioned 0.2.1/code 3, downloaded the public 0.3.0 assets. Both requested install permission and Android confirmation, installed code 4, preserved their encrypted saved-device records, and subsequently reported the latest version. See [installer results](artifacts/updater-install.log). The release source archive is the code snapshot from before this post-publication check; this additional evidence is also attached to the GitHub release.

## Evidence

- [Build and lint](artifacts/v3-build.log), [JVM results](artifacts/v3-unit-tests.json)
- [Direct Wi-Fi results](artifacts/wifi-results.json), [network addresses/no forward](artifacts/wifi-network.json)
- [Meta native tests](artifacts/v3-native-tests.log), [IPv4 entry](artifacts/address-entry-test.log)
- [Update archive validation](artifacts/updater-validation.log)
- [Connected Meta panel](artifacts/meta-wifi-connected.png)

## Remaining hardware checks

No physical S25 or Quest 2 was attached. The reported home-network failure cannot be confirmed fixed on those exact devices yet. Physical router multicast/isolation behavior, One UI permissions, Quest controller/keyboard delivery, physical audio output, install-permission UI, latency, heat and battery life still need device testing. Audio capture quality and the full legacy control regression results below are the 0.2 baseline; the native audio/input checks above were rerun for 0.3.

Meta Spatial Simulator runs these Android panel APKs; the separate Meta XR Simulator is for immersive OpenXR apps. The custom pairing/transport has automated checks but no independent audit. Saved-credential streams do not provide forward secrecy if their secret is later disclosed.

---

# Historical 0.2.0 baseline (not rerun in full for 0.3)

Test date: December 7, 2026 (America/New_York).

## Delivered behavior

The phone and Quest apps now include permitted app-playback audio, native multi-touch paths, pinch buttons, two-finger drag, vertical/horizontal wheel input, scroll buttons, and saved devices for reconnecting without entering another key. Both apps must be updated because version 0.2 uses a new wire protocol.

Saved credentials use Android Keystore encryption. The phone can revoke an individual headset; revocation disconnects that peer and rotates the enrollment key. Android still requires capture consent for each new sharing session. Local mDNS discovery can refresh a saved phone address, with a last-address fallback and manual address editing.

## Test environments

| Component | Environment |
| --- | --- |
| Phone integration | Android 15 / API 35 emulator, 1080 × 2400 |
| Compatibility and permission tests | Android 16 / API 36 emulator |
| Quest panel | Meta Spatial Simulator 210.0.0.55.411, Android API 34 |
| Meta tools | Meta VR CLI 1.11.0.60.18; APK launch, transformed UI inspection/input |
| Android tools | ADB, SDK build-tools 35, UI Automator, instrumentation, logcat, apksigner |
| Build | JDK 17, Gradle 8.11.1, Android Gradle Plugin 8.9.2 |

No physical Galaxy S25 or Quest 2 was connected. The emulators communicated through a PC TCP forward because their virtual networks are separate. These results do not measure a physical Wi-Fi link.

Meta Spatial Simulator runs this Android panel app. Meta XR Simulator is the separate OpenXR runtime for immersive apps; this project has no OpenXR scene. See [Meta's panel simulator documentation](https://developers.meta.com/vr/documentation/android-apps/spatial-sim-overview/).

## Validation

- **Build and signing:** both APKs build; Android lint reports 0 errors, with 4 phone warnings and 13 Quest warnings. Warnings concern localization, backup/API compatibility declarations, custom view conventions, drawing allocations and target API compatibility. Both APKs use development signing and pass APK Signature Scheme v2 verification.
- **18 JVM tests pass:** encrypted bidirectional traffic, authentication failures, tampering/replay, bounds, Unicode, viewport mapping, saved/revoked credentials, multi-pointer timing/path round trips and audio packet validation.
- **8 native Android tests pass on Meta Spatial Simulator and Android 16:** real multi-pointer MotionEvents, reused pointer IDs after lifting/re-touching, single-pointer two-finger fallback, cancellation and rotation, wheel directions, AudioTrack playback/mute, encrypted Keystore storage/forgetting and mDNS identity resolution with address fallback.
- **12 v0.2 integration checks pass:** remembered pairing; two real phone pointers for zoom in/out; two-finger dragging through the Meta panel and phone AccessibilityService; scroll down/up; encrypted captured audio; saved reconnect and mute controls; reconnect after both app processes restart and a new capture session; active-peer revocation; removing a saved phone; enrollment-key rotation on revocation; fresh pairing afterward; no Android runtime crashes.
- **16 original control regression checks pass on the final build:** system capture consent, wrong-key rejection, authenticated pairing, view-only restrictions, taps, long presses, text entry, drag scrolling, landscape capture/input, Home, Recents/Back, disconnect/reconnect, phone Stop, new-session key rotation, lock revocation and absence of AndroidRuntime crashes.
- **Android 16 capture compatibility passes:** notification denial, capture cancellation without projection, subsequent entire-screen approval, authenticated stream, JPEG decoding and portrait/landscape resizing. The 25-second probe received 44 frames during mostly static content, with 576 × 1280 portrait and 1280 × 576 landscape captures. This is not a frame-rate benchmark.
- **Audio permission denial passes:** refusing RECORD_AUDIO disables audio; cancelling the subsequent capture dialog starts no projection. Screen-only sharing then starts successfully without audio permission.

The fixture generated a **1,000 Hz** tone. The final five-second capture contained **250 packets / 240,000 stereo sample frames** of PCM16 at 48 kHz, estimated frequency **995.2 Hz** (within the test's 30 Hz tolerance), RMS **7052.9**. This verifies the phone capture and encrypted transport path. Native AudioTrack tests separately verified advancing playback position and mute controls. No listening test on physical headset speakers was performed.

The input checks follow Android's [MotionEvent wheel conventions](https://developer.android.com/reference/android/view/MotionEvent.html): horizontal wheel input and vertical wheel input require different signs when converted into finger movement.

## Findings addressed during testing

- Saved reconnect was tested independently from Accessibility permission. Android disables the service after an explicit force-stop on the test phone; the pairing still reconnects in view-only mode. The test re-enables Accessibility separately to continue control checks. The app does not bypass that permission.
- Forgetting a headset also rotates the current enrollment key, preventing reuse of the key from that sharing session.
- Reused native pointer IDs preserve separate contact paths instead of overwriting a lifted finger's earlier path.
- The gesture queue discards expired, disconnected and rotated input; navigation clears queued gestures. Audio queues are bounded and discard old packets during congestion.
- The UI harness waits for consent screens, resets rotation after returning from the launcher and distinguishes dialog buttons from similarly named controls beneath a dialog.

## Limits and hardware checks

- Gestures replay after release and are limited to two seconds, five contact paths and 64 sampled points per path. Actual multi-controller event delivery depends on the Quest shell; explicit zoom and two-finger controls are available when only one pointer is exposed.
- Playback capture respects Android/app opt-outs. Calls and microphone input are not forwarded. Protected content remains subject to Android restrictions. Audio is uncompressed, with no tight audio/video synchronization or adaptive codec.
- mDNS was tested through Android registration/resolution APIs within a simulator. Cross-device discovery after real DHCP/router changes still needs a hardware check.
- Physical S25/One UI permissions, Quest 2 controller behavior, speaker output, Wi-Fi latency, sustained streaming, heat and battery life remain unverified.
- The custom encrypted transport has automated checks but no independent security audit or forward secrecy. This is a sideloadable development build, not an app-store release.

## Evidence and reproduction

- [Build log](artifacts/build-verification.log), [unit tests](artifacts/unit-tests.xml), [APK signatures](artifacts/apk-signatures.log), [APK hashes](artifacts/apk-sha256.json)
- [Meta native tests](artifacts/android-instrumentation.log), [Android 16 native tests](artifacts/android16-instrumentation.log)
- [Feature test log](artifacts/feature-test.log), [12 structured feature results](artifacts/feature-results.json)
- [Control regression log](artifacts/device-test.log), [structured regression results](artifacts/device-results.json)
- [Captured audio probe](artifacts/audio-capture-test.log), [audio permission tests](artifacts/audio-permission-test.log)
- [Android 16 capture log](artifacts/android16-test.log), [decoded landscape frame](artifacts/probe-landscape.png)
- [Meta controls screenshot](artifacts/meta-v2-controls.png)

Build with `scripts/build.ps1`. Run `scripts/features_smoke.py` and `scripts/device_smoke.py` on disposable Android/Meta emulators; the latter installs local build outputs and runs the native instrumentation APK when present. `scripts/api36_smoke.py` and `scripts/audio_permission_smoke.py --phone emulator-5558` cover Android 16 compatibility and audio denial. Installation and reconnect instructions are in [README.md](README.md).

Test capture sessions and TCP forwards were released after the runs. The development emulators were shut down after packaging.
