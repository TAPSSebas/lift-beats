# Two-phone test

This checks what a virtual phone cannot, on a Nothing Phone (1) and Phone (4b).

## Install

The simplest way is to open the [latest release](https://github.com/TAPSSebas/lift-beats/releases/latest) on each phone and install the APK. To install a test build that also writes measurements:

1. On each phone, open Settings > About phone and tap the build number seven times. Then turn on **USB debugging** in Developer options.
2. Connect the phone by USB and accept the prompt on its screen.
3. In the project folder on the Mac, run this once per phone, with only one phone connected at a time:

```bash
~/Library/Android/sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Main test

1. On both phones, turn on airplane mode, then turn Wi-Fi back on (and Bluetooth, if using Bluetooth headphones). No Wi-Fi network needs to be connected.
2. Phone A: **Create a room**. Phone B: **Scan a friend's code**, then scan phone A's code.
3. On each phone, open Music, allow access, and play a song.
4. Hold the talk button on each phone in turn. The friend should hear you, and their music should get quieter.
5. With headphones on, turn on **Open microphone** on both phones and turn both screens off. Talk now and then for 15 minutes.
6. Open **Show connection details** on the Connect screen while talking. With Bluetooth earbuds and music playing, "Microphone" should say "Phone" and "Sound" should stay "Bluetooth full quality". **The music should not get worse while you talk.**
7. In Settings, set **Microphone** to **Earbuds** and talk again. Your friend should hear you through the earbuds, but expect call-quality music while you talk.

Then swap: phone B creates and phone A joins.

## Also try

| Try | Expected |
|---|---|
| Take out or switch off the earbuds while talking | Changes to the phone's microphone, and back when they return |
| Hold to talk and speak at once | Note whether the first word is cut off |
| Walk away until voice stops, then return | Reconnects by itself |
| Leave, then **Rejoin the last room** | Joins without a scan |
| Receive a phone call (airplane mode off) | Music and microphone pause, your friend sees "On a phone call", and both return |
| Open microphone, then stay silent | Your friend's music returns to full volume |
| Tap a friend's name in the room | Their own volume and mute appear |

## Shared queue (from 1.0)

1. In a room, phone A opens the menu next to a song that phone B does not have, and taps **Play for everyone**.
2. Phone B should start playing it too, at the same moment. Put one earbud of each phone in your ears and listen for an echo.
3. Phone B adds a song that phone A does not have. Pause, skip and drag the waveform on either phone: both should follow.
4. Do it again with Bluetooth earbuds. Each brand adds its own delay, so a small difference is expected.
5. Turn **Play along** off on one phone: that phone keeps its own music.
6. Repeat with **Connection** set to **Bluetooth**. Songs then take much longer to arrive.

## Stats (from 1.0)

Talk, play a song for at least 30 seconds and leave the room. Then open **Settings > Your stats**. The average level only appears while **Beep when I talk too loud** is on.

## Joining with a link

1. Phone A: **Create a room**, then **Send invite link** and pick an app such as WhatsApp.
2. Phone B: tap the link, then **Join**. If a web page opens first, tap **Open in Lift Beats**.

Receive the message before you lose internet.

## Joining without an invite

1. Phone A: **Create a room**. Phone B: **Find rooms nearby**, then tap phone A's name.
2. Both phones show a six-digit code. If it is the same, tap **Same code** on B and **Allow** on A.

## Bluetooth only

This has never run on real phones, because a virtual phone has nobody to connect to.

1. On both phones, set **Settings > Connection** to **Bluetooth**. Turn Wi-Fi off.
2. Create and join a room as above, and talk. Note the delay shown under **Show connection details**.
3. Repeat with Bluetooth earbuds and music, which share the same radio. Note any stutter.
4. Walk away until it drops, then return.

## If a phone cannot create or join

1. Use the same app version on both phones: codes and links from 0.3 do not work with older versions.
2. Turn on Location, turn off the phone's own hotspot, and turn Wi-Fi off and on.
3. When joining, Android may show its own window. Tap the network, then **Connect**. This can take over a minute.
4. If it still fails, tap **Share these messages** at the bottom of Settings.

## Loudness beep

- The level shows only while your microphone is live. You can try it alone after **Create a room**.
- **Beep at** sets the limit, from 50 to 100 dB. The switch turns the feature off completely.
- The number is an estimate, and it falls as the microphone gets further from your mouth. Earbuds and the phone read differently, so calibrate with the microphone you will use. To calibrate, speak steadily next to a real sound meter and move **Calibration** until both agree.
- Only you hear the beep, but on loudspeaker your microphone may pick it up. Use headphones.

## Open microphone with friends close by (from 1.1)

Everyone needs version 1.1 and earbuds in.

1. Stand one to two meters apart, both with **Open microphone** on, and take turns talking. The first sentences may echo. After about ten seconds you should no longer hear yourself.
2. Talk at the same time. Some words may be lost. Note whether it is acceptable.
3. Walk ten meters apart. Everything should come through as usual.
4. Put down weights near an open microphone without talking. Most of it should stay out. Then talk softly, and note whether first words are missing.
5. If something is worse than before, try again with **Voices only** or **Stop echo from friends nearby** off, and tell which one it was.

## Earbud button (from 1.1)

1. Turn on **Talk with the earbud button** in Settings and open a room with music playing.
2. Hold the button that normally pauses music, talk, and let go. Rising pips mean the microphone is on, falling pips that it is off.
3. If holding does something else, press once to start and once to stop. Write down which earbuds you used.
4. Skipping songs should still work.

## Full-screen talk button (from 1.1)

Tap **Full-screen talk button** in a room. The screen should stay on, any touch should talk, and only sliding the bar at the top all the way should close it.

## Soundwave bar

While a friend talks, the line at the top of the app should become moving waves: higher when they talk louder, flat again when they stop. It needs a second phone; your own voice does not move it.

## Spotify (from 0.8)

1. In Music, tap **Spotify** near the top (or Settings, **Spotify**), then **Turn on access**. If Android says "App was denied access", follow steps 2 and 3 on that screen.
2. Play a song in Spotify and return. The title should appear, and pause and skip should work.
3. In a room, have a friend talk. Note whether Spotify gets quieter, pauses, or does not react, and whether it recovers.
4. Talk yourself with Bluetooth earbuds in. Spotify should keep its quality.

## Vibration (from 1.0.1)

1. Tap play and skip, drag through a song, flip a switch, and hold **Hold to talk**. Each should give one short tap, with talking the firmest. Opening pages, scrolling and typing should give none.
2. If nothing vibrates, check Android's own touch vibration setting, because Lift Beats follows it.
3. In a room, have a friend listen while you press **Hold to talk**. Note whether they hear the vibration.
4. Settings > Appearance > **Vibration** turns it all off.

## Volume settings

- **Lower my music**: with music playing, have a friend talk. Try 10 dB, 20 dB and off. The change is heard at once.
- **Volume boost > Music**: raise it a little at a time, starting at a low phone volume.
- **Microphone volume**: ask your friend whether you sound louder or quieter. A strong boost also raises background noise.

## Getting the results back

Test builds write a report for each session with delay, loss, output type and drops. With the phone connected:

```bash
~/Library/Android/sdk/platform-tools/adb pull /sdcard/Android/data/app.liftbeats.spike/files/reports reports
```

## Results

| Question | Phone (1) hosts | Phone (4b) hosts |
|---|---|---|
| Joins by QR code | not tested | not tested |
| 15 minutes with screens off | not tested | not tested |
| Earbud microphone works, music recovers after | not tested | not tested |
| Round trip and loss | not tested | not tested |
| Rejoins without a scan | not tested | not tested |
| Finds the room nearby, codes match | not tested | not tested |
| Bluetooth only: works, delay, stutter with earbuds | not tested | not tested |
| Music keeps its quality while talking (Automatic) | not tested | not tested |
| Shared queue plays at the same moment | not tested | not tested |
