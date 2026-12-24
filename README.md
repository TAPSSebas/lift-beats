# Lift Beats

An Android app for listening to your own music while talking to friends nearby, with no internet, mobile data, accounts or servers.

**Status: early test app.** It checks that phones can connect and talk while music plays. The Music screen shows sample songs for now; the real music library, playlists and Bluetooth voice link are not built yet.

## What works so far

- Host a Wi-Fi Direct network and join it with an invite link or a QR code
- Encrypted live voice for up to 5 phones, with hold-to-talk or open microphone
- Music from a file on the phone, which can get quieter while a friend talks (3 to 30 dB, or off)
- Earbud microphone by default, with the phone's as an option
- A beep in your ears when you talk too loud, with an adjustable limit and an off switch
- A soundwave bar that moves with your friends' voices
- Microphone volume, from -20 to +20 dB
- Music, Connect and Settings screens in dark and light, with five color presets
- Five app styles that work with every color: Dots, Smooth, Studio, Terminal and Arcade

Two real phones have connected with version 0.2. Longer sessions still need testing. See [the phone test](docs/PHONE_TEST.md) and [the architecture](docs/ARCHITECTURE.md).

## Build

Needs JDK 21, Android SDK platform 37.1, NDK 29.0.14206865 and CMake 4.1.2. Runs on 64-bit ARM phones with Android 12 or newer.

```bash
./gradlew :core:design:testDebugUnitTest :feature:music:testDebugUnitTest :voice:testDebugUnitTest :link:session:test :app:assembleDebug
```

## Layout

| Folder | Contents |
|---|---|
| `link/session` | Encryption, membership, relay and reconnection (plain Kotlin) |
| `voice` | Microphone, Opus codec, jitter buffer, loudness meter, playback |
| `core/design` | Themes, icons and shared components |
| `feature/music`, `feature/connect`, `feature/settings` | The three screens |
| `app` | Navigation, Wi-Fi Direct, music playback |
