# Two-phone test (step 1.5)

This checks the risky parts on the real Nothing Phone (1) and Phone (4b) before the full app is built.

## Install

1. On each phone, open Settings > About phone and tap the build number seven times. Then turn on **USB debugging** in Developer options.
2. Connect the phone by USB and accept the prompt on its screen.
3. In the project folder on the Mac, run this once per phone, with only one phone connected at a time:

```bash
~/Library/Android/sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Main test

1. On both phones, turn on airplane mode, then turn Wi-Fi back on (and Bluetooth, if using Bluetooth headphones). No Wi-Fi network needs to be connected.
2. Phone A: **Create a room**. Phone B: **Scan a friend's code**, then scan phone A's code.
3. Open a music file on each phone.
4. Hold the talk button on each phone in turn. The friend should hear you, and their music should get quieter.
5. With headphones on, turn on **Open microphone** on both phones and turn both screens off. Talk now and then for 15 minutes.
6. Open **Show connection details** on the Connect screen while talking. "Microphone" should say "Earbuds" and your friend should hear you through them. "Sound" may say "Bluetooth CALL quality" while you talk; with the talk button, it should return to "Bluetooth full quality" about 5 seconds after you stop.
7. Turn off **Use the earbuds' microphone** in Settings and compare the music quality.

Then swap: phone B creates and phone A joins.

## Also try

| Try | Expected |
|---|---|
| Take out or switch off the earbuds while talking | Changes to the phone's microphone, and back when they return |
| Hold to talk and speak at once | Note whether the first word is cut off |
| Walk away until voice stops, then return | Reconnects by itself |
| Leave, then **Rejoin the last room** | Joins without a scan |
| Receive a phone call (airplane mode off) | The microphone pauses, then returns |

## Joining with a link

1. Phone A: **Create a room**, then **Send invite link** and pick an app such as WhatsApp.
2. Phone B: tap the link, then **Join**. If a web page opens first, tap **Open in Lift Beats**.

Receive the message before you lose internet.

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

## Soundwave bar

While a friend talks, the line at the top of the app should become moving waves: higher when they talk louder, flat again when they stop. It needs a second phone; your own voice does not move it.

## Volume settings

- **Lower my music**: with music playing, have a friend talk. Try 10 dB, 20 dB and off. The change is heard at once.
- **Microphone volume**: ask your friend whether you sound louder or quieter. A strong boost also raises background noise.

## Getting the results back

Each session writes a report with delay, loss, output type and drops. With the phone connected:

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
