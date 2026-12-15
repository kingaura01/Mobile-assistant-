# Mobile Assistant — Mani Mode


**Mobile Assistant** is a native Android voice assistant built with Kotlin and Jetpack Compose.
Dark pro dashboard design with a glowing neon-green AI core, Mani Mode branding,
voice commands, spoken replies, quick-command buttons and a conversation panel.

**Developed by Muhammad Suleman (Mani Mode)** — https://manimode.site


## Features (working)

- Pro heavy dark dashboard: glowing animated AI core, greeting card, live clock,
  status cards (Voice / Battery / Service), conversation panel, quick commands.
- Tap the big **MIC** button and speak (Urdu/English). Replies are spoken back
  with Android TextToSpeech and shown in the conversation panel.
- Type commands in the command box if you do not want to speak.
- Voice/typed commands:
  - `time` / `waqt`, `date` / `tareekh`
  - `battery`
  - `torch on` / `torch off` (flashlight)
  - `open youtube`, `open whatsapp`, `open camera`, `open settings`
  - `open game` (MANI MINI CITY — play.manimode.site)
  - `open website` (manimode.site), `open store` (store.manimode.site),
    `open facebook` (facebook.com/Manimode375)
  - `search <anything>` (Google search)
  - `tell me a joke`, `who are you`, greeting, thanks
- Foreground notification service with a Stop action (SERVICE ON / OFF buttons).
- Runtime microphone and notification permission requests.

## Honest limitations

- No wake-word engine: tap MIC to talk, it does not listen continuously.
- The background service is a notification/lifecycle foundation; it does not
  capture audio in the background.
- No online LLM/AI backend is bundled, so advanced questions are not answered yet.
- No WhatsApp message sending, calls, SMS or accessibility automation.
- Voice quality depends on the TextToSpeech engine installed on the phone.

## Install the APK

1. Download the APK from https://manimode.site (Mobile Assistant download) — the APK binary is not stored in this repo; this repo holds the full source code.
2. On the phone, allow "Install unknown apps" for your browser/file manager.
3. Install and open **Mobile Assistant**.
4. Allow microphone permission when asked, tap **MIC**, and say "time" or "open game".

## Build from source (Android Studio)

1. Install Android Studio (JDK 17 included).
2. Open this folder in Android Studio.
3. Let Gradle sync finish (internet needed first time).
4. Build > Build Bundle(s) / APK(s) > Build APK(s).
5. APK appears at `app/build/outputs/apk/debug/app-debug.apk`.

Package: `site.manimode.jarvis` · minSdk 26 · targetSdk 35 · Kotlin + Jetpack Compose

## Links

- Website: https://manimode.site
- Game: https://play.manimode.site
- Store: https://store.manimode.site
- Facebook: https://www.facebook.com/Manimode375

---
Credit: **Mani Mode** — Muhammad Suleman (Mani Mode)
