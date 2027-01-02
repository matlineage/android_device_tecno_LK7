# The LED matrix of the Tecno Pova 8 Pro (LK7)

The round display on the back is a 15x15 grid of LEDs with the corners missing, which
leaves 177. Each has a brightness but no color. This page explains how to use it from an app, and how it works
underneath for anyone who changes `matrix/`.

Contents: [Drawing from your own app](#drawing-from-your-own-app) ·
[How it works](#how-it-works) · [Music spectrum](#music-spectrum) ·
[Stock animations](#stock-animations) ·
[Live frames](#live-frames) · [Shell commands](#shell-commands) ·
[What was tested](#what-was-tested)

## Drawing from your own app

The LK7Matrix app in this device tree lets any app draw, once the user allows it. You
send a 15x15 picture as often as you like; nothing is written to storage.

`matrix/demo` is a complete example with two apps. **Matrix demo** plays a few animations;
`Animation.java` is the part to play with. **Matrix viewfinder** shows the camera on the
matrix, so you can see yourself while the back camera points at you, and takes photos after
a countdown. `MatrixConnection.java` does the steps below for both. They are part of the ROM.
To try a change, build it in the Lineage tree and install it over the included one:

    m LK7MatrixDemo
    adb install -r out/target/product/LK7/product/app/LK7MatrixDemo/LK7MatrixDemo.apk

To write your own in Android Studio:

1. Copy the two files in `matrix/api/` to `app/src/main/aidl/`, with their folders, and
   turn on `buildFeatures { aidl = true }`.

2. Add to the manifest:

       <uses-permission android:name="org.lineageos.lk7.matrix.permission.DRAW" />
       <queries>
           <package android:name="org.lineageos.lk7.matrix" />
       </queries>

3. Ask for the permission at run time, like for the camera:

       requestPermissions(new String[] {"org.lineageos.lk7.matrix.permission.DRAW"}, 0);

4. Connect and draw:

       private final IBinder token = new Binder();   // keep it as long as you draw
       private IMatrixSession session;

       bindService(new Intent().setClassName("org.lineageos.lk7.matrix",
               "org.lineageos.lk7.matrix.LiveService"), connection, BIND_AUTO_CREATE);

       // in onServiceConnected():
       session = IMatrixService.Stub.asInterface(binder).open(token);

       // for every frame:
       byte[] pixels = new byte[225];
       pixels[y * 15 + x] = (byte) 255;
       session.draw(pixels);

       // when done:
       session.close();

Good to know:

- `pixels` goes row by row from the top left, as you look at the back of the phone.
  0 is off and 255 is the brightness set in Settings.
- Positions without an LED are ignored. Row by row, this many are missing on **each**
  side: 5, 3, 2, 1, 1, 0, 0, 0, 0, 0, 1, 1, 2, 3, 5.
- `open()` returns null while another app has the matrix.
- 30 frames per second is plenty. If you send faster than the lights can follow, frames
  are skipped.
- **Repeat a still picture at least every few seconds.** After 10 seconds without a frame
  the lights go off, in case an app hangs.
- Your frames replace the music spectrum, which comes back after `close()`.
- Notifications, calls and the charging animation interrupt your frames. Keep drawing,
  yours come back by themselves.
- Frames are also ignored while the user has the matrix or "Animations from apps" turned
  off, or at night with "Off at night".

## How it works

    your app ──draw()──> LK7Matrix ──AIDL + shared memory──> stock LED HAL
                                                                  │ ioctl
                          LED controller (HK32F0301) <──I2C── stock kernel driver

| Part | Where |
|---|---|
| LK7Matrix app, uid system | `matrix/` |
| HAL `vendor.hardware.tranled.ITranLed/default`, version 1 | `/vendor/bin/hw/vendor.hardware.tranled-service` |
| Animations and settings of the HAL | `/odm/etc/led/` |
| Which grid positions have an LED | `/odm/etc/led/display_mask.json` |
| Kernel driver | `/dev/tran_led`, `/dev/tran_led_buff` |
| Controller firmware | `/odm/firmware/hk32fxxx_lk7.bin` |

Everything below LK7Matrix is stock and comes from the vendor and odm images. The HAL
source is not public. The interface in `matrix/aidl/` was recovered from the stock
framework and only has the methods that are used:

| Transaction | Method | Purpose |
|---|---|---|
| 3 | `TranSetEffect(TranLedEvent)` | play or stop a stock animation |
| 9 | `TranLedCtrl(int[])` | start or end live frames |
| 10 | `getRingBuffer()` | shared memory for live frames |
| 11 | `getRingBufferInfo()` | its size |
| 12 | `notifyDataAvailable(int[])` | show a live frame |

AIDL numbers methods from 0 and transactions from 1, so the files say `= 2` for
transaction 3. The HAL is one service with one state: whoever calls last wins. That is
why all apps go through LK7Matrix.

SELinux: only system_server and shell may call the HAL in the stock policy.
`matrix/sepolicy` adds system apps, which is why LK7Matrix runs as uid system.

## Music spectrum

On by default, "Music" in Settings turns it off. `Spectrum.java` listens while an app plays
with `USAGE_MEDIA`, through an audio policy that copies the sound (`ROUTE_FLAG_LOOP_BACK_RENDER`).
The sound is still played as usual, and nothing is recorded while no music plays. Apps that
forbid capturing their sound stay dark. The copy is made before the volume is applied, so the
spectrum also moves when the volume is 0 or Android has muted the app.

`SpectrumBars.java` turns 2048 samples at a time into 15 bars from 50 Hz to 15 kHz, 60 times
per second. Like the foreground of the spectrum in the status bar, they show the sound of
that moment on a fixed scale, without smoothing or falling peaks.

The window is Blackman-Harris, so a pure tone lights 1 to 4 bars. Low tones are the widest: the
FFT steps are 21.5 Hz apart, and the lowest bars are only one step wide.

## Stock animations

`TranSetEffect` plays an animation from `/odm/etc/led/effects/<id>.json`. `Handler` is a
bitmask that tells the HAL which of the other fields to use:

| Bit | Field | |
|---|---|---|
| 1 | `Effect_id` | |
| 2 | `LedColor` | not used on this phone |
| 4 | `Brightness` | stock default 50 |
| 8 | `Loop` | 1 is once, 255 is forever |
| 512 | `BatteryLevel` | 0 to 100, for effect 48 |

So playing something once is `Handler` 13 (1 + 4 + 8), the battery level is 525, and
turning the lights off is `Handler` 1 with `Effect_id` 0. `LedColor` is never empty: the
stock framework sends one `TranLedColor` with only zeros.

Effects used by LK7Matrix: 7 to 18 notifications (7 WhatsApp, 15 Telegram, 18 all
others), 19 missed call, 42 incoming call, 48 charging. Some others: 21 to 27 games,
28 and 29 music, 32 to 37 and 54 to 58 decorations, 38 boot, 46, 50 and 51 countdowns.
The full list is in `/odm/etc/led/tran_led.xml`.

## Live frames

1. `getRingBuffer()` returns a header (not needed) and 4 data buffers as ashmem files.
   Call it before `getRingBufferInfo()`, it creates them. Map the data buffers.
2. `TranLedCtrl({3, 1})` starts live mode.
3. For each frame, write it to buffer *n* and call `notifyDataAvailable({0, n})`. Use the
   buffers in turn. The HAL copies the frame before it returns.
4. `TranLedCtrl({3, 0})` ends live mode. Effect 0 then turns the lights off.

Two traps:

- **A live frame has 177 bytes, not 225.** It holds only the positions that have an LED,
  row by row. A full 15x15 grid gives a scrambled, swirly picture. The buffer size of 225
  is misleading, and the JSON files of the stock animations do use all 225.
- `notifyDataAvailable` needs exactly two numbers. The first is ignored. With a third
  one, 1 to 3, the HAL shows a test pattern instead.

`Matrix.java` does all this, including the conversion.

## Shell commands

As root over adb. Play the notification animation once, then turn the lights off:

    adb shell service call vendor.hardware.tranled.ITranLed/default 3 i32 1 i32 88 \
        i32 13 i32 18 i32 1 i32 1 i32 16 i32 0 i32 0 i32 0 i32 50 i32 1 \
        i32 0 i32 0 i32 0 i32 0 i32 0 i32 0 i32 0 i32 0 i32 0 i32 0 i32 0

    adb shell service call vendor.hardware.tranled.ITranLed/default 3 i32 1 i32 88 \
        i32 1 i32 0 i32 1 i32 1 i32 16 i32 0 i32 0 i32 0 i32 0 i32 0 \
        i32 0 i32 0 i32 0 i32 0 i32 0 i32 0 i32 0 i32 0 i32 0 i32 0 i32 0

The numbers are: present, size of the event, `Handler`, `Effect_id`, one color (count,
present, size, three zeros), `Brightness`, `Loop`, `Frequency`, `Scale`, `Time`, `Temp`,
`Weather`, `BatteryLevel`, `Timer` and four spare fields. The answer `00000000 00000001`
means it worked.

Logs:

    adb logcat -s LK7Matrix             # the app
    adb logcat -s TranLed TranLedAlgo   # the HAL, very detailed

## What was tested

On a phone with the stock vendor image and a Lineage 24.0 GSI, with shell commands and a
small test program:

- Effects 18, 42 and 48, and turning them off.
- Live frames: a letter F shows upright and not mirrored. The HAL took 9 ms per frame and
  accepted 92 per second. How many of those the LEDs really show is not known.
- LK7Matrix in Lineage 24.0, run as a DSU, and Matrix viewfinder with both cameras.
