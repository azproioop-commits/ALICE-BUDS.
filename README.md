# ALICE BUDS 0.3.0

Android-first Russian offline voice assistant for Android phones and Bluetooth earbuds.

## Current prototype
- Vosk offline Russian speech recognition.
- User starts a microphone foreground service from the visible app; it listens for "Алиса".
- After the wake phrase, it accepts a command and speaks a Russian response using Android TextToSpeech.
- Initial commands: open settings/Bluetooth, open Yandex/Telegram/YouTube, open camera, web search, set timer/alarm, media pause/next/previous, tell time.
- The Russian small model downloads on first activation (~45 MB) and is stored locally.

## Android limitations and privacy
- Microphone permission and a persistent foreground-service notification are required.
- Start listening while the app is visible. Android/MIUI may stop the service because of battery management, force-stop, or reboot. Always-on operation is not guaranteed after force-stop or reboot.
- Wake phrase detection is performed by Vosk, not Yandex. This is a separate assistant; it does not provide Yandex's proprietary skills or account integration.
- Speech recognition runs locally after the model download. Audio is not uploaded by this app.
- Media controls depend on the active music player's media session.

## Build
GitHub Actions runs `gradle assembleDebug` on pushes to main and uploads the debug APK artifact.
