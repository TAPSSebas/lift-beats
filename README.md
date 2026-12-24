# Lift Beats

An Android app for listening to your own music while talking to friends nearby, with no internet, mobile data, accounts or servers.

**Status: test app.** Everything below is built and passes automatic tests on a virtual phone. Voice over Bluetooth, earbuds, range and battery life still need testing on real phones.

## What works so far

- Your music on the phone (MP3, WAV, FLAC, AAC, M4A, OGG) by song, album, artist, folder or playlist, with search, queue, shuffle, repeat and lock-screen controls
- Rooms over Wi-Fi or Bluetooth, joined with an invite link, a QR code, or by finding them nearby and comparing a code
- Encrypted live voice for up to 5 phones, with hold-to-talk or an open microphone that skips silence
- Mute, and a separate volume and mute for each friend
- Automatic reconnection
- Music that can get quieter while a friend talks (3 to 30 dB, or off) and pauses for phone calls
- Automatic microphone choice that keeps music on Bluetooth earbuds at full quality
- Boosts for music (up to +15 dB), friends' voices (up to +20 dB) and your microphone (up to +30 dB)
- A beep in your ears when you talk too loud, with an adjustable limit and an off switch
- A soundwave bar that moves with your friends' voices
- Music, Connect and Settings screens in dark and light, with five color presets
- Four app styles that work with every color: Smooth, Studio, Terminal and Arcade

Two real phones have connected with version 0.2. Longer sessions still need testing. See [the phone test](docs/PHONE_TEST.md) and [the architecture](docs/ARCHITECTURE.md).

## Build

Needs JDK 21, Android SDK platform 37.1, NDK 29.0.14206865 and CMake 4.1.2. Runs on 64-bit ARM phones with Android 12 or newer.

```bash
./gradlew :core:design:testDebugUnitTest :music:library:testDebugUnitTest :music:player:testDebugUnitTest :voice:testDebugUnitTest :link:session:test :app:assembleDebug
```

## Layout

| Folder | Contents |
|---|---|
| `link/session` | Encryption, membership, relay and reconnection (plain Kotlin) |
| `music/library`, `music/player` | Scanning, playlists, playback and queue |
| `voice` | Microphone, Opus codec, jitter buffer, loudness meter, playback |
| `core/design` | Themes, icons and shared components |
| `feature/music`, `feature/connect`, `feature/settings` | The three screens |
| `app` | Navigation, Wi-Fi Direct, nearby search, Bluetooth, the room service |
