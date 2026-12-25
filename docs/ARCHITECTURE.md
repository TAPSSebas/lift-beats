# Lift Beats: Phase 1 architecture proposal

Status: **approved** (24 December 2026). Step 1.5, the connection and voice test app, connects the two phones; its 15-minute test is still open. See [PHONE_TEST.md](PHONE_TEST.md). Step 2, the interface, is built.

Items marked **[test]** come from engineering judgement, not documentation. They must be proven on the real phones.

## 1. The main question

> What is the best way to connect several phones locally and carry live voice while music keeps playing, without internet?

**One phone hosts a Wi-Fi Direct group, and the others join it directly. Voice travels as encrypted Opus packets over UDP, relayed by the host. Music plays from each phone's own storage in the same app. The earbuds' own microphone is used when earbuds are connected; the phone's microphone is the fallback and an option.**

- **Wi-Fi Direct needs no router, internet or SIM**, and has far more capacity than voice needs.
- **The app can choose the network name and password** (Android 10+), so one QR code can carry everything needed to join.
- **The host relays voice.** Each phone sends one stream, and adding a friend does not change what the others send.
- **Bluetooth is the fallback for two phones**, not the main route.

## 2. Target phones

| | Nothing Phone (1) | Nothing Phone (4b) |
|---|---|---|
| Android | 15, final version; updates ended July 2026 | Ships with 16; three years of upgrades reported |
| Chipset | Snapdragon 778G+ (not re-checked) | Snapdragon 6 Gen 4 |
| Wi-Fi | Wi-Fi 6 (not re-checked) | Wi-Fi 6 in most listings; sources disagree |
| Bluetooth | 5.2 (not re-checked) | 6.0 |

Consequences:

- **Minimum Android 12 (API 31).** This covers both phones and most friends' phones, and avoids the older Bluetooth permission model.
- **Target API 36 at first.** Apps that target API 37 must request the new `ACCESS_LOCAL_NETWORK` permission. We will design the permission screen for it and move up later.
- **No dependence on Android 16-only features**, because the Phone (1) will never get them. That rules out app-chosen hotspot names through `startLocalOnlyHotspotWithConfiguration`.

## 3. Connection options compared

| Option | Phones | Verdict |
|---|---|---|
| **Wi-Fi Direct group with fixed name and password** | Several; limit depends on the phone | **Primary** |
| **Same Wi-Fi network or a manual hotspot** | Several | **Supported.** Same voice code, found automatically with mDNS |
| Local-only hotspot | Several | **Backup host mode.** Before Android 16 the system picks a name and password, so friends must scan a new code each session |
| **Bluetooth LE (L2CAP channel)** | 5 | **Fallback.** Needs no Android pairing screen and is found by scanning. Shares the radio with Bluetooth headphones, so expect more delay and possible stutter **[test]** |
| Bluetooth Classic (RFCOMM) | 2 | Rejected: needs Android pairing or a phone made visible by hand |
| Wi-Fi Aware | Several | Rejected: optional hardware, not confirmed on these phones |
| Google Nearby Connections | Several | Rejected: needs Google Play services and hides which radio is used |

### Joining

1. The host taps **Create**. The app starts the group and shows a QR code with the network name, password, and the host's public key.
2. A friend scans it. The app joins as a Wi-Fi Direct client using that name and password.
3. If that fails, it falls back to Android's Wi-Fi request API (`WifiNetworkSpecifier`). Android shows an approval dialog the first time and can skip it for an access point already approved.
4. The host's details are saved, so reconnecting does not need a new scan **[test]**.

### Finding rooms nearby

A host announces its room over mDNS on the Wi-Fi network it is on, and over Bluetooth LE. The announcement holds a tag that changes every hour, which only a phone with the invite can recognise. If the host allows it (on by default), it also holds the host's name, so others can ask to join.

Someone without an invite pairs first. The guest commits to a secret, both sides reveal, and both phones show a six-digit code made from everything exchanged. The host allows it and the guest confirms it; only then does the invite travel, encrypted for that guest. An attacker in between has one chance in a million of matching codes.

The guest tries the same Wi-Fi network, then Wi-Fi Direct, then Android's Wi-Fi window, then Bluetooth. A setting limits this to Wi-Fi or Bluetooth. One host serves Wi-Fi and Bluetooth friends in the same room. If the host's Wi-Fi network disappears, it is rebuilt while the room goes on.

### Invite links

A link and the QR code carry the same invite: a random token and the host's public key. The Wi-Fi Direct name and password are worked out from the token, which keeps both short. If the host had to use a hotspot, the invite also holds that network's name and password and is longer.

- The invite sits after `#` in the address, so it is never sent to the website. The website is static and lives in `web/`.
- Android opens the link straight in the app once it has verified the website; until then the browser shows a page with an **Open in Lift Beats** button.
- Joining is always confirmed by the user. Whoever has the link can join while nearby.
- Receiving a message needs internet. The room itself does not.
- `web/.well-known/assetlinks.json` lists the app's signing key. A release key must be added there.

### When Wi-Fi Direct does not start

The first phone test (app 0.1) had a Phone (1) that could neither create nor join, while the other phone created at once. The cause is not confirmed. Since 0.2:

- Hosting starts on 2.4 GHz, which every phone can see. 5 GHz is an option.
- Hosting counts as started only when the group exists, because Android reports success earlier than that.
- If Wi-Fi Direct fails, the host opens a local-only hotspot. Its name and password change each time, so friends must scan again.
- The app logs the phone model, Android version and Wi-Fi state, and the messages can be shared.

### Connection loss

- A heartbeat runs every second. After 3 seconds of silence the friend shows as "Reconnecting".
- Retries back off from 1 to 15 seconds and stop after 2 minutes, or when the user disconnects.
- If the host leaves, the session ends with a clear message. Automatic host handover is out of scope for v1.

## 4. Voice

```
mic -> echo/noise/gain processing -> silence gate -> Opus encode -> encrypt -> UDP or Bluetooth -> host relay
host relay -> decrypt -> jitter buffer -> Opus decode -> mix friends -> speaker/headphones
```

- **Opus**, mono, 20 ms frames, about 24 kbit/s, with loss concealment. Five phones talking at once is still under roughly 1 Mbit/s in total.
- **Own small pipeline rather than full WebRTC.** WebRTC is the strongest alternative: its jitter buffer and echo control are excellent. But it is built around IP networks, so Bluetooth would need a second voice system. One packet format over both links is simpler. We pay for that by writing and tuning a jitter buffer.
- **If the Wi-Fi test in section 8 shows poor quality, switch Wi-Fi voice to WebRTC.** The `voice` module boundary allows it.
- **Push-to-talk is the default**; open mic is optional, starts muted, and does not send silence. The limit between voice and silence follows the background noise.
- **Delay shown in the app is an estimate:** half the round trip, plus the buffer, plus 60 ms for Android's own audio.
- **Target delay:** under 150 ms mouth to ear with wired headphones or the speaker **[test]**. Bluetooth headphones add their own delay, which the app cannot remove.
- **Group size:** designed for up to 5 phones. Only the sizes we test will be advertised.

### Voices only, and friends nearby (version 1.1)

Both work on an open microphone and can be switched off. They are small calculations in Kotlin, without a model or library.

- **Voices only** (`VoiceDetector`): the gate opens once the deep and the bright part of the sound repeat together at the pitch of a voice for 60 ms. The 120 ms before that is kept and sent along. In simulations with speech it kept over 97% of the words, and blocked about 80% of synthetic metal clangs, all of which passed before. It does not clean noise that sounds while someone talks, and other people's voices and sung music still count as voices.
- **Friends nearby** (`EchoGuard`): with two open microphones close together, a voice reaches both phones and the second one sends it back. Noise suppression cannot help, because it is a real voice. Each phone compares the last second of what it recorded with what each friend sends. The same quick changes inside words, with the same delay several times in a row, mean that the friend is nearby. From then on the microphone that hears a voice loudest wins: the other phone stops sending it, and the owner's phone does not play what still arrives. In simulations the own voice came back 98% of the time without it, and at most 5% after ten seconds with it. When two people nearby talk at once, some words are lost **[test]**.
- Microphone boosts would spoil that comparison, so each packet carries the level from before the boost, as an extension in Opus padding (`LevelTag`). Older versions skip it.

### Earbud button

Earbud buttons reach the app through Android's media session, or as a key when the app is on screen. Android keeps a long press of the play button for its assistant when the app is in the background, and most Bluetooth earbuds only report a finished press. So `ButtonTalk` accepts both: hold and let go, or press once to start and once to stop. A press that was not ended closes after six seconds of silence. While earbuds use their own microphone over classic Bluetooth, they may send the button as a phone-call command, which apps cannot see **[test]**.

### Encryption

A standard Noise handshake from an existing library, not home-made cryptography, sets up keys between phones. The QR code carries the host's key, so a stranger on the network cannot impersonate the host. On connections made without a QR code, both people compare a short code. The host relays audio and is trusted by the group.

## 5. Music and voice together

The usual problem is Bluetooth headphones. When an app uses their microphone, they switch from the music profile (A2DP) to the call profile (HFP), and music sounds like a phone call.

| Mode | Microphone | Music quality |
|---|---|---|
| **Automatic (default)** | Phone while music plays on classic Bluetooth earbuds, otherwise earbuds | Full while talking |
| **Earbuds** | Always the earbuds | Call quality on classic Bluetooth while talking |
| **Phone** | Always the phone | Full |

Wired and LE Audio earbuds do not have this problem, so Automatic uses their microphone.

- **Why Automatic:** before 0.7 the earbuds' microphone was always used, and music quality dropped whenever the user talked. That is a limit of classic Bluetooth, not something an app can repair.
- **Earbud link:** it opens when the user talks and closes 5 seconds after they stop. Opening it takes a moment, so the first word of push-to-talk can be cut off **[test]**.
- **Loudspeaker:** the user's own music is lowered during push-to-talk so it does not reach friends. An open microphone there shows an echo warning.
- **Boosts:** music uses Android's loudness effect, up to +15 dB. Voices use the app's own gain, which backs off on peaks.
- **Mixing:** Android already mixes several streams from one app. Only the music player asks for audio focus, so music and voice never pause each other.
- **Ducking:** the app lowers its own music when a friend speaks, by an adjustable amount.
- **Echo:** Android's voice microphone source uses echo cancellation where the phone has it. Whether it also removes our own music from the loudspeaker is uncertain, hence push-to-talk there **[test]**.
- **Incoming call:** the microphone stops, music pauses, and friends see "On a call". Music resumes afterwards if it was playing.
- **Background use:** the voice service must start while the app is open; Android then lets it continue with the screen off. The mic cannot be started from the background.

### Talking-loudness warning

The app estimates how loudly the user talks and beeps in their own headphones above a limit they choose (50 to 100 dB). It can be turned off completely.

- **The dB value is an estimate.** Android recommends, but does not require, a standard microphone level, and distance changes the reading. A calibration setting corrects the offset.
- **The meter changes the microphone setting.** Android's call setting may level out loud and quiet speech, so the app uses the speech-recognition setting while the meter is on. Echo cancellation is still requested, but the effect on voice quality needs testing **[test]**.
- It measures only while the microphone is already live. No sound is stored.

## 6. Technology

| Area | Choice |
|---|---|
| Language and UI | Kotlin, Jetpack Compose, Material 3 with a custom theme |
| Music | Media3 ExoPlayer and `MediaSessionService` (background play, lock-screen controls) |
| Library data | MediaStore, folder import through the system picker. Playlists and queue are small JSON files and settings use SharedPreferences; a database would add weight without a benefit at this size |
| Voice | AudioRecord/AudioTrack first; Oboe only if measured delay requires it. libopus through the NDK |
| Structure | Coroutines and Flow, Gradle modules, no injection framework |

Flutter and React Native were rejected: the difficult parts would all be native Android code anyway.

MP3, WAV, FLAC, AAC, M4A (AAC) and OGG are covered by Media3 and Android's decoders. M4A files containing Apple Lossless may not play, and will show an error that says so.

### Spotify

Lift Beats controls the installed Spotify app through Android's media sessions. It does not play Spotify's songs itself.

- **Why not Spotify's own developer tools:** since [February 2026](https://developer.spotify.com/blog/2026-02-06-update-on-developer-access-and-platform-security) a new app is limited to five registered users and its developer needs Premium.
- **Permission:** Android requires [notification access](https://developer.android.com/reference/android/media/session/MediaSessionManager) for this. The service behind it is empty, and its manifest turns off delivery of every notification type. Apps installed from a file may first need **Allow restricted settings** in App info.
- **Lowering:** while a friend talks, the app asks Android for ducking focus. Android or Spotify decides how much quieter it gets, or may pause it **[test]**. The dB setting and music boost cannot reach Spotify's sound.
- **Microphone:** Spotify counts as music, so the Automatic choice protects its quality too. With the choice set to Earbuds, Spotify's sound may move to another output while talking, because only Spotify can route it **[test]**.

### Vibration

`core:design` lists every vibration in `Buzz`, and screens ask for one through `LocalBuzz`. Only `MainActivity` turns them into Android's haptic constants, so the phone maker's tuning and the user's touch vibration setting apply, and no vibrate permission is needed. How strong they feel differs per phone **[test]**.

### Shared queue

Everyone in a room can add songs, and all phones play the same one at the same moment. `link:jam` holds the logic and knows nothing about Android.

- **One queue:** the host owns it. Guests send commands, repeated until the host answers, so a lost packet never loses a button press.
- **Songs:** each file is named by its SHA-256, so a damaged copy is noticed and a song is sent only once. Files travel inside the encrypted room connection in small parts, and voice always goes first. Copies are deleted when the room closes.
- **Start:** a song starts once every listening phone has it, or after 25 seconds.
- **Same moment:** each phone measures the difference between its clock and the host's from the quickest round trip. It corrects small errors by playing up to 4% faster or slower, and larger ones with a jump. Bluetooth earbuds add a delay the app cannot measure **[test]**.
- **Your own queue** waits, and returns paused when the shared one ends or the room closes.
- **Limits:** Spotify songs cannot be shared, because the app never has their files. Over Bluetooth a song can take minutes to arrive. Every phone needs version 1.0 or newer.

### Scrubbing

The player draws the loudness of the whole song in 120 bars, so a drop is visible. It decodes a short piece for each bar, once per song, and keeps the result in the cache. Moving the finger away from the bar while dragging makes it more precise.

### Stats

Counted per day for 90 days, then added to one total, in a file of a few kilobytes. It is excluded from backups and never sent. Talking time comes from the voice detector, so an open microphone in silence does not count. The average level needs the loudness meter, because the normal voice mode evens out loud and quiet talking.

### Size and energy (version 1.0)

Measured on a virtual phone, so real phones will differ:

| | |
|---|---|
| Download | 6.6 MB (the unshrunken test builds are about 45 MB) |
| Memory while hosting a room and playing a shared song | 57 MB |
| Processor, open room with nobody talking, screen off | about 1% of one core |
| Processor, no room and no music | about 0% |

The voice output stays open during a room. Closing it in silence would save a little energy, but Bluetooth earbuds would then swallow the first half second of what a friend says.

### Workouts (Pro)

`:workout:log` is plain Kotlin: exercises, plans, sets, records, the saved form and the leaderboard messages. `:feature:workout` has the screens. `Trainer` in the app writes `training.json` after every change with `AtomicFile`, so a crash or an empty battery costs at most the set being typed. A file that cannot be read is kept under another name and never written over.

The leaderboard (`Board`) lives only while a room is open. Whoever shares repeats their numbers every five seconds, the host passes them on, and someone who stops disappears after about twenty seconds. Phones with the normal version ignore these messages.

The rest timer uses an alarm that only works while Android keeps the app alive. That is so during music and rooms. Otherwise, with the screen off, the signal can come late or not at all **[test]**.

Pro has the same app ID and version code as 1.1, so either can be installed over the other.

### Modules

```
app             navigation, room service, Wi-Fi Direct, nearby search, Bluetooth
core:design     theme and reusable components
music:library   scanning, folders, artwork, playlists
music:player    playback, queue, lock-screen session
link:jam        shared queue, song transfer, common clock
link:session    encryption, pairing, members, relay, reconnect, packet links
voice           capture, codec, silence gate, jitter buffer, mixing, microphone choice
feature:music / feature:connect / feature:settings
```

### Interface (step 2)

- Three sections: Music, Connect and Settings. The mini-player shows on all of them, and an open room shows on the others, so a live microphone is never hidden.
- Screens receive plain state and an actions interface. They know nothing about Android services, which keeps them easy to replace and test.
- Dark, light and system themes, each with five presets. A test checks that all text reaches a contrast of 4.5 to 1.
- Four styles (Smooth, Studio, Terminal, Arcade) change lettering, corners, panels, stand-in covers and waves, and never colors, so every style works with every preset. They live in `AppStyle` in `core:design`; screens do not know which one is active. They use Android's own fonts, so nothing extra is bundled.
- Playing music needs no microphone permission. It is only asked for when creating or joining a room.
- Lowering music while a friend talks is optional, from 3 to 30 dB (10 by default).
- While a room is open, a bar at the top shows waves that follow the loudness of friends' voices. It is drawn from the sound being played, not a canned animation, and stops redrawing when nobody talks.
- Microphone volume runs from -20 to +30 dB. It is applied after the loudness meter, so the beep still judges the real voice, and boosts back off on loud peaks instead of clipping.

Sessions know only `PacketLink`, never Wi-Fi or Bluetooth. That lets tests run five phones over a simulated link that loses and delays packets.

## 7. Limitations to accept

- **Range** is that of phone Wi-Fi, reduced by walls and bodies. There is no phone-to-phone mesh.
- **Force-stopping the app** ends music and voice. Aggressive battery settings may too; we will test this on Nothing OS.
- **Home Wi-Fi** may drop on a phone that joins through the fallback path.
- **Signal strength** is not available for every link type. The app will show measured delay and packet loss instead of inventing a bar.
- **iOS later:** an iPhone could join an Android host's Wi-Fi and use the same voice protocol. iOS apps cannot create a hotspot, use Android's Wi-Fi Direct, or open general Bluetooth Classic links to phones. Android would always host.

## 8. Roadmap

I recommend one change to the requested order: **test the risky part before building the interface.**

| Step | Result | Done when |
|---|---|---|
| **1.5 Connection and voice test** | Bare test app | Both Nothing phones, in airplane mode with Wi-Fi on, talk for 15 minutes with music playing and screens off |
| 2 UI foundation | Navigation, theme, components | All three sections work in dark and light themes |
| 3 Music player | Full local player | Every format plays, with background and lock-screen control |
| 4 Connectivity | Full connection manager | Create, join, drop and reconnect work on Wi-Fi and Bluetooth |
| 5 Voice | Push-to-talk, open mic, mute | Delay and packet loss measured and recorded |
| 6 Audio integration | Routing modes, ducking, calls | Each row of the section 5 table tested |
| 7 Hardening | Battery, 3+ phones, long sessions | Results documented |

### Status of steps 3 to 7 (version 0.7)

Built, and tested automatically:

- **3:** all six formats play and seek on a virtual phone; queue, playlists, lock-screen controls and playback with the screen off work.
- **4:** nearby search, pairing and joining over a real Wi-Fi network; pairing against a simulated attacker and lost packets; rebuilding after Wi-Fi is switched off.
- **5 and 6:** mute, per-friend volume, silence gate, and pausing for a call.
- **7:** five simulated phones talking at once for 20 seconds with 3% loss and up to 40 ms of uneven delay per hop.

Only real phones can show: anything over Bluetooth, earbuds, range, real delay, battery life, and long sessions with the screen off. [The phone test](PHONE_TEST.md) covers these.

### Status of version 1.0

Added and tested automatically: the shared queue in both directions, as host and as guest, in the real app; scrubbing; stats; joining through a link; and a friend closing the room. The shrunken release build was also used by hand: updating from 0.7, hosting for a second person on a computer, playing with the screen off, and opening the scanner.

Step 1.5 must answer:

1. Can each phone host, and can the other join by name and password?
2. Does the group survive 15 minutes with both screens off?
3. Does Bluetooth headphone music stay at full quality while the phone's mic is live?
4. What are the real delay and packet loss?
5. Does saved-host reconnection work without a new scan?

An emulator cannot answer these. Both phones are needed, with USB debugging on.

### Build setup

Java 21 is in `~/Library/Java/JavaVirtualMachines` and the Android SDK is in `~/Library/Android/sdk`. The folder name "Lift Beats" contains a space, which some native build tools handle badly. The current build works with it.

## 9. Sources

- [Wi-Fi Direct configuration](https://developer.android.com/reference/android/net/wifi/p2p/WifiP2pConfig.Builder) and [Wi-Fi Direct guide](https://developer.android.com/develop/connectivity/wifi/wifip2p)
- [Local-only hotspot](https://developer.android.com/develop/connectivity/wifi/localonlyhotspot) and [WifiManager](https://developer.android.com/reference/android/net/wifi/WifiManager)
- [Wi-Fi peer-to-peer request API](https://developer.android.com/develop/connectivity/wifi/wifi-bootstrap)
- [Local network permission](https://developer.android.com/privacy-and-security/local-network-permission)
- [Background audio rules in Android 17](https://developer.android.com/about/versions/17/changes/bg-audio)
- [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
- [Audio focus](https://developer.android.com/media/optimize/audio-focus) and [voice microphone source](https://developer.android.com/reference/android/media/MediaRecorder.AudioSource)
- [Media3 supported formats](https://developer.android.com/media/media3/exoplayer/supported-formats)
- [Bluetooth music and call profiles](https://docs.unity.com/en-us/vivox-core/developer-guide/android/bluetooth-profile-management)
- [Nearby Connections strategies](https://developers.google.com/nearby/connections/strategies)
- [Phone (1) end of updates](https://9to5google.com/2026/07/04/nothing-officially-ends-phone-1-software-updates-with-a-final-farewell/) and [Phone (1) Android 16 decision](https://www.notebookcheck.net/Nothing-Phone-1-officially-slated-to-miss-out-on-Android-16-upgrade.1112400.0.html)
- [Phone (4b) at GSMArena](https://m.gsmarena.com/nothing_phone_(4b)-ampp-14781.php) and [PhoneRanked](https://phoneranked.com/phones/nothing/phone-4b/)
