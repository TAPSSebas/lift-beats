# Lift Beats Pro (beta 0.1.1)

An Android app for listening to your own music while talking to friends nearby, with no internet, mobile data, accounts or servers.

This branch is Lift Beats 1.1.1 plus workout tracking. The normal version, with only music and talking, is on the `main` branch. Both are the same app to your phone: installing one replaces the other and keeps your music lists, settings and workouts.

It needs a 64-bit ARM phone with Android 12 or newer.

Everything below is built and passes automatic tests on a virtual phone. Voice over Bluetooth, earbuds, range and battery life have not been tested on real phones yet.

## Workout tracking

- Make workouts from about 80 common exercises, or add your own
- Start one in the gym, and enter weight and reps after every set. The numbers of last time are filled in
- Each set is saved on the phone at once. No internet or Wi-Fi is needed
- Rest timer, history, records and a progress line for each exercise
- Kilograms or pounds, and a copy of all your training that you can save and open
- A leaderboard for friends in the same room, from phone to phone. Off until you turn it on

## What else it does

- Your music on the phone (MP3, WAV, FLAC, AAC, M4A, OGG) by song, album, artist, folder or playlist, with search, queue, shuffle, repeat and lock-screen controls
- A waveform you can tap or drag to jump to any part of a song, such as the drop
- A shared queue: anyone in the room adds songs, and everyone hears them at the same moment, also without having the file
- Optional control of the Spotify app: see what plays, pause, skip and scrub (not tested with the real Spotify yet)
- Rooms over Wi-Fi or Bluetooth, joined with an invite link, a QR code, or by finding them nearby and comparing a code
- Encrypted live voice for up to 5 phones, with hold-to-talk or an open microphone that skips silence
- A voice filter for the open microphone, and echo removal for friends who stand close together
- Talking with the earbud button, or with the whole screen as one big talk button
- Mute, and a separate volume and mute for each friend
- Automatic reconnection
- Music that can get quieter while a friend talks (3 to 30 dB, or off) and pauses for phone calls
- Automatic microphone choice that keeps music on Bluetooth earbuds at full quality
- Boosts for music (up to +15 dB), friends' voices (up to +20 dB) and your microphone (up to +30 dB)
- A beep in your ears when you talk too loud, with an adjustable limit and an off switch
- A soundwave bar that moves with your friends' voices
- Stats about your talking, rooms and music, kept only on your phone
- Music, Connect and Settings screens in dark and light, with five color presets
- Four app styles that work with every color: Smooth, Studio, Terminal and Arcade

Two real phones have connected with version 0.2. Later versions still need that test. See [the phone test](docs/PHONE_TEST.md) and [the architecture](docs/ARCHITECTURE.md).

## Privacy

Workouts stay on your phone. Only with **Share my numbers** on, friends in your room who use Pro see your name, this week's workouts and total weight, and your estimated maxes for bench, squat and deadlift.

There is no account, server, advertising or tracking. Voice and shared songs go straight from phone to phone and are encrypted. Friends see the name you choose, which starts as your phone's model, so change it if you like. With **Let people nearby ask to join** on, people close by can see that name while your room is open. Addresses are removed from the messages you can share for help.

## Build

Needs JDK 21, Android SDK platform 37.1, NDK 29.0.14206865 and CMake 4.1.2. Runs on 64-bit ARM phones with Android 12 or newer.

```bash
./gradlew test lintDebug :app:assembleRelease
```

## Layout

| Folder | Contents |
|---|---|
| `link/session` | Encryption, membership, relay and reconnection (plain Kotlin) |
| `link/jam` | The shared queue: order, song transfer and common clock (plain Kotlin) |
| `music/library`, `music/player` | Scanning, playlists, playback and queue |
| `voice` | Microphone, Opus codec, jitter buffer, loudness meter, playback |
| `core/design` | Themes, icons and shared components |
| `feature/music`, `feature/connect`, `feature/settings` | The three screens |
| `app` | Navigation, Wi-Fi Direct, nearby search, Bluetooth, the room service, stats |
