# AK Voice Assistant

Android assistant prototype (Android 8.0+, minSdk 26).

Features in this revision:
- 10-second local voice profile capture.
- Russian wake phrase "Треш 26" using the device speech recognition service.
- Basic commands for volume, flashlight, camera, settings, Wi-Fi panel and launching selected apps.
- Accessibility scanning of interactive controls on the currently open screen.
- Save a spoken phrase for a scanned control and attempt to click it later in the same app.
- APK build workflow remains in GitHub Actions.

Setup: install APK, grant microphone permission, record the owner profile, enable AK Voice Assistant in Android Accessibility settings, open the target app, return to the assistant and scan the screen, assign a phrase, then start voice control.

Limitations: Android exposes only controls that an app makes available through Accessibility. Custom game controls, canvas-rendered interfaces and some protected screens cannot be scanned. The current acoustic voice vector is an experimental prototype, not secure biometric authentication. Ukrainian language selection, robust speaker verification, phone contact-name resolution, full YouTube media control, floating training overlay, and import/export are not yet implemented.