# LineageOS 24.0 for the Tecno Pova 8 Pro (LK7)

| | |
|---|---|
| SoC | MediaTek MT6878 (64-bit only) |
| Codename | `LK7` (stock: `TECNO-LK7`, product `LK7-OP`) |
| Display | 1208x2644, 520 dpi, up to 144 Hz |
| Stock base | `LK7-16.3.0.165SP09(OP006PF001AZ)`, vendor is Android 14 (API 34) |
| Kernel | stock GKI `6.1.157-android14-11` |

**Status: installed on a phone and running.** system, system_ext and product are flashed to
slot b, and the phone starts and restarts normally. Kernel, boot images, recovery, vendor and
firmware are still stock. The boot images and recovery from this tree have never been tried.
See [What works](#what-works).

Is your phone on another stock version, or did Tecno release a new one? See
[docs/STOCK_VERSIONS.md](docs/STOCK_VERSIONS.md).

> **This tree needs patches in other projects.** They are not part of LineageOS, and
> `repo sync` does not apply them. Without them the build finishes normally, but
> fingerprint does not work. See step 2 of [Build](#build).

## What works

With the stock kernel, vendor and recovery. The volume keys and the camera button were tested on
a real install, the rest in a DSU with the same system side.

Rows that mention my forks only apply to a build [with my changes](#building-with-my-changes).

| Feature | State | What it needed |
|---|---|---|
| Mobile data (LTE, 5G) | works | |
| Cameras | all three work | `vendor.camera.tran.nums=1`, or the ultrawide stays hidden |
| 2x crop zoom in Aperture | built in; worked in good light when installed as an update | source patch and overlay, see [Aperture at 2x](#aperture-at-2x) |
| Stock camera app | optional; photos, 2x, night, Pro, panorama, video, dual video and slow motion worked as a normally installed app; now built in | Tecno's settings file, see [Stock camera](#stock-camera) |
| Fingerprint unlock | works, screen on only | source patch, see [Fingerprint](#fingerprint) |
| Fingerprint icon and lock screen | works | icon size and text position in `overlay/LK7SystemUI`; a patch hides the circle until a fingerprint is set up |
| VoLTE calls and SMS | work in both directions | MediaTek's IMS apps and source patches, see [VoLTE](#volte-and-vowifi) |
| VoLTE on XL Axiata | works | carrier overlay, Lineage does not offer it there by default |
| Call volume | works | `MtkInCallService` and 15 volume steps, see [Call volume](#call-volume) |
| Tap to wake | works | small app and key layout, see [Tap to wake](#tap-to-wake) |
| Camera button | works | key layout and overlay, see [Camera button](#camera-button) |
| Bluetooth headsets | music and calls work | the profile switches from stock `/system` in `product.prop`; Android leaves them off by default |
| Wi-Fi and hotspot | work | |
| Hotspot switched on before the first unlock after a restart | works | Android started it with a random name and password, because the settings can't be read yet; the tile in my `frameworks/base` fork now waits for the unlock |
| Notification counters on the status bar icons | work | source changes in my `frameworks/base` and Settings forks, switch in Settings > Mat extras, on by default |
| Auto-rotate upside down (Mat extras, quick settings tile) | works | source changes in my `frameworks/base`, Settings and Launcher3 forks; home and lock screen too; fingerprint setup and the apps chosen in Mat extras (by default only Tecno's camera app) stay upright, and so does recents when opened from them |
| IR blaster | works | nothing, any remote app that supports a built-in IR blaster |
| LED matrix | works | the app in `matrix/`, see [LED matrix](#led-matrix) |
| GPS | works | uses GPS, Galileo and BeiDou; first position in about 9 seconds |
| NFC | detects cards | without an app for the card Android shows nothing |
| Auto-rotate, automatic brightness, screen off at the ear | work | |

Not tested yet: emergency calls, the boot images and recovery from this tree, and OTA updates. Video calls are off.

VoWiFi and NFC payments are not tested either, and I don't plan to, because I don't use
them. Reports are welcome.

## How it works

There is no kernel source, so only the Android side is built:

| From source | Stock, via `extract-blobs.py` |
|---|---|
| system, system_ext, product | boot (kernel), dtbo |
| init_boot | vendor, odm |
| vendor_boot (recovery, first stage fstab) | vendor_dlkm, odm_dlkm, system_dlkm |
| vbmeta, vbmeta_system, vbmeta_vendor | dtb and 246 kernel modules inside vendor_boot |

Things that follow from that:

- Anything `device.mk` installs to vendor or odm is dropped without an error. Use
  product or system_ext.
- `sepolicy/vendor` only affects recovery.
- The Transsion `tr_*` partitions are not used. Soong refuses unknown partitions
  in super, so they cannot be added to `BOARD_MAIN_PARTITION_LIST`.

## Build

1. Start with LineageOS 24.0 and add this device tree:

       repo init -u https://github.com/LineageOS/android.git -b lineage-24.0 --git-lfs
       mkdir -p .repo/local_manifests
       curl -fo .repo/local_manifests/lk7.xml https://raw.githubusercontent.com/matlineage/android_device_tecno_LK7/lineage-24.0/local_manifests/lk7.xml

   That is plain LineageOS, which is what most people want. To add my own changes to
   LineageOS, see [Building with my changes](#building-with-my-changes) before you go on. Then:

       repo sync

2. **Apply the source patches, and do it again after every `repo sync`.**

       device/tecno/LK7/patches/apply.sh fingerprint
       device/tecno/LK7/patches/apply.sh ims
       device/tecno/LK7/patches/apply.sh camera
       device/tecno/LK7/patches/apply.sh aperture

   | Patches | Needed for | Changes | Without them |
   |---|---|---|---|
   | `fingerprint` | under-display fingerprint | `frameworks/base` | builds with a warning, fingerprint does not work |
   | `ims` | VoLTE, VoWiFi | `frameworks/base`, `build/soong` | set `LK7_WITH_IMS=false`, see below |
   | `camera` | stock camera app | `frameworks/base` | builds fine, the stock camera can freeze when switching to video |
   | `aperture` | 2x crop zoom in Aperture | `packages/apps/Aperture` | builds fine, 2x only enlarges the normal image |

   The script skips patches that are already applied and stops with an error if one no
   longer fits. They are written for LineageOS 24.0; other ROMs may need them adjusted.
   They are left as uncommitted changes, so `repo sync` can drop them or refuse to
   update those projects.

3. Get the stock images into `vendor/tecno/LK7`. Without arguments the script asks
   where to take them from. It needs `erofs-utils` 1.5 or newer.

       cd device/tecno/LK7
       ./extract-blobs.py                            # asks
       ./extract-blobs.py --images ~/lk7_dump --slot b
       ./extract-blobs.py --adb                      # rooted phone, read-only

   All images should be reported as `known`. The dump has two different firmware
   versions; **use slot b**. adb mode takes about 10 minutes. After Lineage's
   vendor_boot is flashed, use the dump instead of adb.

   The result is about 2.3 GB with files over GitHub's 100 MB limit, and it is
   proprietary. Generate it on the build host, do not push it.

4. Build.

       source build/envsetup.sh
       breakfast LK7
       mka bacon

VoLTE and VoWiFi are included by default. To leave them out, run
`export LK7_WITH_IMS=false` before `breakfast`. The `ims` patches are not needed then, and
`extract-blobs.py --no-ims` works without `erofs-utils`.

### Building with my changes

Optional, and a matter of taste. The phone does not need it. My forks of `frameworks/base`,
Settings, Launcher3, the clock, the keyboard and some other projects change how LineageOS looks and
works: notification counters on the status bar icons, auto-rotate upside down, a font picker, a
spectrum in the status bar, seconds on the lock screen, no dynamic lock screen clock, other defaults
and the settings page "Mat extras". They can change at any time.

Add the manifest before `repo sync` in step 1:

    curl -fo .repo/local_manifests/matlineage.xml https://raw.githubusercontent.com/matlineage/manifest/main/manifests/matlineage.xml

It gets the projects over SSH, which needs a GitHub account with an SSH key. Without one, change
`ssh://git@github.com/matlineage` in that file to `https://github.com/matlineage`.

The source patches of step 2 are needed either way. The installed ROM I test with has these changes;
plain LineageOS with the current device tree has not been tested lately.

### Building with the stock camera

Optional. Tecno's camera app next to Aperture. `extract-blobs.py` only takes it with `--camera`,
which reads 4 GB more. It needs `java`; `baksmali` and `smali` come from the source tree if they
are not installed:

    ./extract-blobs.py --images ~/lk7_dump --slot b --camera

The script replaces the whole output directory, so give `--camera` every time you run it.
`device.mk` includes the app when the files are there. To build without it, run
`export LK7_WITH_CAMERA=false` before `breakfast`. What works is in [Stock camera](#stock-camera).

### Google apps

Optional. Tested in one build, where Google's setup ran. Stock recovery only takes zips signed by Tecno, so a GApps
zip cannot be flashed the usual way. Build
[MindTheGapps](https://gitlab.com/MindTheGapps/vendor_gapps) into the image instead.

1. From the top of the source tree, get the apps. This needs `git-lfs`.

       cp device/tecno/LK7/local_manifests/gapps.xml .repo/local_manifests/
       repo sync -c vendor/gapps

2. Check that the big files are really there. This must show about 100 MB, not a few hundred
   bytes. If it is tiny, run `git -C vendor/gapps lfs pull`.

       ls -lh vendor/gapps/arm64/proprietary/product/priv-app/Phonesky/Phonesky.apk

3. Build as in step 4 above. `device.mk` includes the apps when `vendor/gapps` exists.

4. Flash `system`, `system_ext` and `product` as in [the install instructions](docs/INSTALL.md#5-install), then wipe data in
   recovery. Later builds that also have the apps should not need a wipe.

5. If Google says the device is not certified, register it at
   <https://www.google.com/android/uncertified>. It asks for the GSF ID, which this shows after
   `adb root`:

       adb shell 'sqlite3 /data/data/com.google.android.gsf/databases/gservices.db \
           "select value from main where name = \"android_id\";"'

During the setup the Play Store gets a list of apps for Tecno phones from Google's server. It
always installs Drive, Photos, Meet, YouTube Music and Google TV, and offers games and other apps.
You can uninstall them afterwards. The empty list package in `gapps/` only keeps Tecno's own list
package away. Turning off the parts of the Play Store that do it worked, but then the setup stayed
on "Getting your phone ready" for 4 minutes, so that was removed again.

To build without them, run `export LK7_WITH_GAPPS=false` before `breakfast`. Google's apps are
proprietary, so do not share builds that have them.

## Flash

**[docs/INSTALL.md](docs/INSTALL.md) has the instructions**, for any stock version and either slot.
They come from one install that worked; other stock versions and slot a have not been tried.

The most important warnings:

- Everything on the phone is wiped. Make the backup of all partitions first.
- Only for the Tecno Pova 8 Pro (`TECNO-LK7`) with an unlocked bootloader.
- Emergency calls have not been tested.
- Never run `fastboot flashing lock` with changed images. It can brick the phone.
- There is no button combination for fastboot, only recovery (Volume Up + Power) leads there.
- Only `system`, `system_ext`, `product` and one flag in `vbmeta` are changed, on the active slot.
  Kernel, recovery, vendor and firmware stay stock.
- Don't use the OTA zip, `adb sideload` or stock updates: they write to the other slot.

What was done on the tested phone, with the exact commands and what was learned about the slots, is
in [docs/INSTALL_TESTED.md](docs/INSTALL_TESTED.md).

## After the first boot

Fingerprint and VoLTE work. Both need the patches from step 2 of [Build](#build).

### Fingerprint

If the build printed `LK7: the fingerprint patch is not applied`, do step 2 of
[Build](#build) and rebuild. The main patch changes only `frameworks/base`, and does nothing on
phones without the Transsion fingerprint HAL. The stock HAL claims an unknown sensor type and
ignores Android's under-display calls, so the patch (`TranUdfps.java`):

- takes the sensor position from `config_udfps_sensor_props` in the overlay
  (centre 604,2398, radius 91 px),
- tells the HAL when the fingerprint UI is visible (`IExSession.sendcommand(10, 1|0)`),
- turns finger detection in the touch driver on and off (`/proc/fingerprint_status`),
- shows a layer called `OnScreenFingerprintDimLayer` while a finger is down. MediaTek's
  composer lights up the panel when it sees that name.

To check it: `adb logcat -s TranUdfps` should print `Using under-display sensor` at
boot. If the icon shows but nothing is read, look for `fingerprint` and `hwcomposer`
messages while pressing. Unlocking with the screen off is not enabled.

`overlay/LK7SystemUI` sets the size of the icon and moves the lock screen text below it.
A second, optional patch (`0002-SystemUI-...`) hides the circle behind the lock icon until
a fingerprint is set up. Android always draws it on phones with an under-display sensor.

### Call volume

Calls were very quiet at full volume. The stock audio HAL takes the call volume level as a
separate message, which plain Lineage does not send. `MtkInCallService` from
`hardware/mediatek` sends it, which fixed this. If calls are quiet, check
`adb logcat -s MtkInCallService` during a call.

### VoLTE and VoWiFi

On by default. VoLTE calls and SMS work in both directions, tested with one carrier. Emergency calls and VoWiFi are not tested yet. If you left IMS out of a build, run steps 2 and 3 above in full, `unset LK7_WITH_IMS`, and run `breakfast LK7` again
before rebuilding.

`extract-blobs.py` takes MediaTek's IMS apps and jars from the stock system_ext; adb mode
can only do that while the phone still has the stock system_ext. Everything else is in
`ims/`.

- This adds jars to the boot class path. If a build does not boot, try one with
  `LK7_WITH_IMS=false`.
- Lineage only offers VoLTE for carriers it knows. This tree adds XL Axiata (Indonesia) in
  `ims/overlay/LK7ImsCarrierConfigRes`; add others there once they work. To test one:
  `adb root; adb shell setprop persist.dbg.volte_avail_ovr 1` (`wfc_avail_ovr` for Wi-Fi
  calling), then reboot.
- In a DSU a reboot goes back to stock. This works without one, until the next restart:
  `adb root; adb shell cmd phone cc set-value -s 0 carrier_volte_available_bool true`
  (`carrier_wfc_ims_available_bool` for Wi-Fi calling).
- `*#*#4636#*#*` > Phone information > menu > IMS Service Status shows if it registered.
- Check `adb logcat -b radio -b main | grep -iE 'ims|wfo'`.
- **Make sure normal and emergency calling still work** before relying on the phone.
- Video calls are off; they need more stock libraries (`vtservice`).

### Tap to wake

Off by default, the switch is in the display settings. The touch driver detects the double
tap and sends key 198, which `taptowake/keylayout/mtk-tpd.kl` maps to wake up. The app in
`taptowake/` passes the setting to `/proc/gesture_function` (`cc1` on, `cc2` off). The
driver only looks at it when the screen turns off.

### Camera button

Stock calls the extra button `Ai_Key`. It sends key 605, which Android does not know, so
`keylayout/gpio-keys.kl` maps it to the standard camera key (`KEYCODE_CAMERA`). Aperture
and Open Camera take a photo with it by default.

Outside the camera it does nothing. Settings > System > Buttons can make it wake the
screen, or open the camera after a long press; both are off by default. For anything else,
use a key mapping app.

To check the button: `adb shell getevent -l /dev/input/event0` shows `025d` for each press.

### Aperture at 2x

The 50 MP main sensor has a crop mode that gives real extra detail at 2x. The driver chooses it by
itself when there is enough light, but only if the app sets Tecno's `transsioncameramode`.
Otherwise it turns the crop mode off for the whole session.

The `aperture` patch lets an overlay add such settings in photo mode, and adds zoom buttons next to
the lens buttons. `overlay/LK7Aperture` uses both, for the main camera. The limits for the light
are in `/odm/etc/vconfig/camera/jsonparams/TranISZConfig.json`.

The overlay uses mode 7. Mode 0, Tecno's own photo mode, is also in `tzSupportModes` of
`/odm/etc/vconfig/camera/tran_project.json`, and that turns on Tecno's photo processing. With it,
apps got 1600x1200 photos, and Ultra HDR photos, which Aperture takes, crashed the camera driver.

Tested with Aperture and the overlay installed on a running phone, in good light: at 2x the sensor
goes to its crop mode and photos are 12 MP Ultra HDR. 1x, ultrawide, front camera and video still
work. By eye, the 2x photos are about as good as those from Tecno's app. It is now
part of the image; these tests were not repeated there.

### Stock camera

Reasons to use it: Pro mode, night mode, and a better 2x. At 2x the app puts the 50 MP main
sensor in its crop mode, so the photo has real extra detail. Aperture needs a patch for that, see
[Aperture at 2x](#aperture-at-2x). After zooming, wait a few seconds before you take the photo: in the tests the sensor
sometimes switched only after 2 to 4 seconds.

Tested with the app installed as a normal app, together with Tecno's settings file: photos with
the back and front camera, 2x, night, Pro, Ultra HD, Sky Shop, panorama, 1080p video, dual video
and slow motion. It is now part of the image; these tests were not repeated there.

- The app is called "Tecno Camera", so that it is not confused with Aperture. Tecno calls it
  "Camera"; the overlay `LK7CameraName` changes the name in all languages.
- `extract-blobs.py --camera` takes the app from the stock system_ext and
  `TranCamera_Overlay_LK7_OP_ui5.apk` from tr_product. That file has the settings for this
  phone. Without it photos are 2 MP and night mode crashes.
- It also takes `libpanorama.so` and `libwideselfie.so` from tr_product. Panorama crashes
  without them; with them it works with the back and front camera.
- `patch_camera.py` changes two things in the app while `extract-blobs.py` runs. Both were tested
  with the app installed as a normal app:
  - The gallery button uses Android's standard request, so you can choose Glimpse or another
    gallery. Before, only Google Photos opened.
  - It completes the first camera session in a way Android 17 accepts. Before, the preview could
    freeze when switching to video after a fresh start.
- The build signs the app with the platform key, because patching breaks Tecno's signature. With
  another key it may not use MediaTek's background service for photos.
- `camera/overlay/LK7Camera` turns off what does not work here, and the usage reports to Tecno:
  - portrait, vlog, AIGC, AI art, makeup and the document scanner: they need libraries that are
    not included (573 MB for all modes)
  - Aqua mode: it is left by holding the power button, which only Tecno's system passes on to
    the app
  - AI Auto Zoom: its results open in Tecno's own gallery
  - effects, filters, frames and background blur in video: they did not work, and the phone
    rebooted once while trying them. The cause is not known.
- `camera/configs` lets the app change secure settings and work across users, as on stock. It
  does not get the status bar and media storage permissions it also asks for.
- The beauty options in video (the smiley icon) run in Tecno's camera driver, and most of them
  visibly work. They did not cause a reboot when tried again with the video effects off.
- Not tested: time lapse, and each makeup style in video.
- The `camera` source patch fixes the same freeze in Android itself
  (`finalizeOutputConfigurations`), for an app that is not patched. It can go once the patched
  app is proven in a build.
- The app has internet access. Its usage reports are off, but it was not checked for other
  traffic.

### LED matrix

`matrix/` is a small app for the lights on the back, in Settings > System > LED matrix.
It plays the stock animations for notifications, incoming calls and the battery level
when a charger is connected. It needs the stock vendor and odm images, which hold the
HAL and the animations. To see what it does: `adb logcat -s LK7Matrix`.

It also shows the spectrum of music and videos while they play. "Music" on the same page turns
that off. It uses a copy of the sound that is played, not the microphone. Tested on the phone,
together with the spectrum in the status bar.

Other apps can draw their own live animations with the user's permission.
[docs/LED_MATRIX.md](docs/LED_MATRIX.md) explains how, and how the matrix works.

Two demo apps are included, in one APK: **Matrix demo** plays animations, and **Matrix
viewfinder** shows the camera on the matrix and takes photos. To leave them out, remove
`LK7MatrixDemo` from `device.mk`.

They ask for permission when you open them. The matrix and "Animations from apps" must be
on in Settings > System > LED matrix.

The stock animations for music, games and the camera countdown are not used.

## Expected gaps

- **Fingerprint** needs a source patch, see step 2 of [Build](#build).
- **Transsion audio extras.** The HALs are in vendor, but nothing in Lineage uses them.
- **Always-on display.** Stock uses its own app; the overlay points doze back at
  SystemUI, untested.
- Builds are signed with the public test keys, with verified boot disabled.

## If it does not boot

- `adb logcat` works early on userdebug builds. For a bootloop, check
  `/sys/fs/pstore` from recovery.
- Bootloader logo only: suspect vbmeta, or vendor_boot and init_boot if you replaced them.
- Lineage animation forever: suspect system or HAL problems, get a logcat.
