# ALICE BUDS

Android companion app for CMF Buds Pro 2 and the official Yandex Alice assistant.

## Current MVP (0.1.0)
- Dark-purple Android interface.
- Launches the Android system assistant through the supported ACTION_ASSIST intent.
- Opens Android assistant-role selection so the user can choose Yandex Alice if the Yandex app exposes that role.
- Explains how to assign Voice Assistant to a CMF earbud gesture in Nothing X.

## Important limitations
This project does not modify earbud firmware and does not embed or impersonate Yandex Alice. It relies on the official Yandex app installed by the user and Android's supported assistant APIs.

Always-on custom wake-word detection ("Алиса" while the phone is locked or the app is in the background) is NOT implemented in this MVP. Android restricts background microphone use, and Yandex does not provide a public third-party SDK granting unrestricted access to Alice's wake-word engine. The supported hands-free route is the phone's configured assistant plus the earbuds' Voice Assistant gesture, where available.

## Build
Open this repository in Android Studio with JDK 17 and Android SDK 35, then build the app module.

## Requirements
- Android 10+ (API 26 minimum in this starter; newer Android recommended)
- Yandex app with Alice installed and configured
- CMF Buds Pro 2 paired over Bluetooth
