# LineageOS 24.0 for the Tecno Pova 8 Pro (LK7)

| | |
|---|---|
| SoC | MediaTek MT6878 (64-bit only) |
| Codename | `LK7` (stock: `TECNO-LK7`, product `LK7-OP`) |
| Display | 1208x2644, 520 dpi, up to 144 Hz |
| Stock base | `LK7-16.3.0.165SP09(OP006PF001AZ)`, vendor is Android 14 (API 34) |
| Kernel | stock GKI `6.1.157-android14-11` |

**Status: builds, and the system side boots.** The built system, system_ext and product
images have run as a DSU on top of stock, with mobile data, all three cameras,
fingerprint unlock and VoLTE. The boot images, recovery and a real install have never been
tried. See [What works](#what-works).

> **This tree needs patches in other projects.** They are not part of LineageOS, and
> `repo sync` does not apply them. Without them the build finishes normally, but
> fingerprint does not work. See step 2 of [Build](#build).

## What works

All of this was tested in a DSU, with the stock kernel and vendor.

| Feature | State | What it needed |
|---|---|---|
| Mobile data (LTE, 5G) | works | |
| Cameras | all three work | `vendor.camera.tran.nums=1`, or the ultrawide stays hidden |
| Fingerprint unlock | works, screen on only | source patch, see [Fingerprint](#fingerprint) |
| Fingerprint icon and lock screen | works | icon size and text position in `overlay/LK7SystemUI`; a patch hides the circle until a fingerprint is set up |
| VoLTE calls and SMS | work in both directions | MediaTek's IMS apps and source patches, see [VoLTE](#volte-and-vowifi) |
| VoLTE on XL Axiata | works | carrier overlay, Lineage does not offer it there by default |
| Call volume | works | `MtkInCallService` and 15 volume steps, see [Call volume](#call-volume) |
| Tap to wake | works | small app and key layout, see [Tap to wake](#tap-to-wake) |
| Camera button | not tested in a build yet | key layout and overlay, see [Camera button](#camera-button) |
| Bluetooth headsets | music and calls work | the profile switches from stock `/system` in `product.prop`; Android leaves them off by default |
| Wi-Fi and hotspot | work | |
| IR blaster | works | nothing, any remote app that supports a built-in IR blaster |
| LED matrix | works | the app in `matrix/`, see [LED matrix](#led-matrix) |
| GPS | works | uses GPS, Galileo and BeiDou; first position in about 9 seconds |
| NFC | detects cards | without an app for the card Android shows nothing |
| Auto-rotate, automatic brightness, screen off at the ear | work | |

Not tested yet: emergency calls, and everything that needs a real install (boot images,
recovery, OTA updates). Video calls are off.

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

1. Sync LineageOS 24.0 with `local_manifests/lk7.xml` in `.repo/local_manifests/`
   (put your GitHub user in it first).

       repo init -u https://github.com/LineageOS/android.git -b lineage-24.0 --git-lfs
       repo sync

2. **Apply the source patches, and do it again after every `repo sync`.**

       device/tecno/LK7/patches/apply.sh fingerprint
       device/tecno/LK7/patches/apply.sh ims

   | Patches | Needed for | Changes | Without them |
   |---|---|---|---|
   | `fingerprint` | under-display fingerprint | `frameworks/base` | builds with a warning, fingerprint does not work |
   | `ims` | VoLTE, VoWiFi | `frameworks/base`, `build/soong` | set `LK7_WITH_IMS=false`, see below |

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

## Flash

This wipes the phone. It needs an unlocked bootloader and `fastboot`.

> **Test your way back before you flash anything.** This phone has no button combination
> for fastboot. Volume Up + Power opens recovery, and fastboot is reached from its menu
> or with `adb reboot bootloader`. Recovery itself runs from `boot`, `init_boot` and
> `vendor_boot`, so if one of those is broken on slot b, the only known way back is the
> recovery on slot a. See [Slot a as a way back](#slot-a-as-a-way-back). Running the system
> images as a DSU does not touch these partitions.

Read first:

- Keep the full dump somewhere safe. It is the way back.
- **Install to slot b, and leave slot a alone.** Slot a has older stock firmware. Its
  recovery works and is your way back, but its Android does not start: its partition table
  points at the same data in super as slot b, with checksums for an older version.
- **While slot a is active, do not use fastbootd, flash or delete partitions, or turn off
  verification.** You would be changing slot b's data.
- Do not use `adb sideload` and do not install stock updates: they write to slot a.
- super is full. The leftover `*-cow` partitions and the big `tr_*` ones must go
  before Lineage fits. That leaves about 12 GiB for system, system_ext and product.
- If the phone currently runs a GSI through DSU, `gsi wipe` below removes it. Without
  that the phone could try to start the old GSI.

`vendor`, `odm`, the `*_dlkm` partitions, `boot` and `dtbo` are already on the
phone if it runs the firmware above, so they are not flashed here.

    cd out/target/product/LK7

    # bootloader fastboot
    adb reboot bootloader
    fastboot getvar current-slot                  # must say b
    fastboot set_active b                         # turns the fallback to slot a on
    fastboot flash init_boot_b init_boot.img
    fastboot flash vendor_boot_b vendor_boot.img
    fastboot flash vbmeta_b vbmeta.img
    fastboot flash vbmeta_system_b vbmeta_system.img
    fastboot flash vbmeta_vendor_b vbmeta_vendor.img
    fastboot reboot fastboot

    # fastbootd, now running from Lineage recovery
    fastboot getvar is-userspace                  # must say yes
    fastboot gsi wipe                             # only if a GSI is installed via DSU
    for p in system system_ext product vendor odm odm_dlkm system_dlkm; do
        fastboot delete-logical-partition ${p}_b-cow
    done
    for p in tr_product tr_region tr_preload tr_carrier tr_company tr_overlayfs tr_misc; do
        fastboot delete-logical-partition ${p}_b
    done
    fastboot flash system_b system.img
    fastboot flash system_ext_b system_ext.img
    fastboot flash product_b product.img
    fastboot reboot recovery

    # Lineage recovery: Factory reset > Format data, then reboot

If fastbootd does not come up after `fastboot reboot fastboot`, the new
vendor_boot is the suspect. Get back to the bootloader, through slot a if needed, and flash
`vendor/tecno/LK7/stock/vendor_boot.img` and `stock/init_boot.img`. Stock fastbootd
can do the rest, and the system partitions can be tried with the stock ramdisks.
`tr_manifest_b` has to stay in that case, the stock fstab cannot boot without it.

### Slot a as a way back

Tested on one phone, with the stock firmware listed at the top. Yours may have something
else in slot a, so test it while slot b still works. If slot a's first boot stage does
not start at all, the phone may be stuck for good. Back up your data first.

    adb reboot bootloader
    fastboot getvar current-slot                  # must say b
    fastboot set_active a                         # must say OKAY
    fastboot reboot recovery

Recovery shows a build number at the top. It must differ from the one slot b's recovery
shows (on the tested phone `301650028` for a, `301650037` for b). Choose "Reboot to
bootloader", not "Reboot system", and never accept a factory reset. Then go back:

    fastboot getvar current-slot                  # says a
    fastboot set_active b                         # must say OKAY
    fastboot reboot

According to the stock bootloader's code, the phone also switches to slot a by itself when
slot b fails to start about 7 times. **That automatic switch has not been tested.** It needs
two things:

- Slot a was made active once, as above. Before that it is disabled.
- `fastboot set_active b` was run after the last normal start of Android. Android marks
  the slot as good each time it starts, and a slot marked as good never falls back. Run
  it again right before flashing `boot`, `init_boot` or `vendor_boot`.

### Back to stock

From the bootloader, with the files of the original dump:

    for p in boot init_boot vendor_boot dtbo vbmeta vbmeta_system vbmeta_vendor; do
        fastboot flash ${p}_b ${p}_b.img
    done
    fastboot flash super super.img      # 15 GB, takes a while; untested on this phone
    fastboot -w

### OTA updates

`mka bacon` makes an OTA zip, but installing it writes to slot a and switches to it, so
slot a's stock recovery is gone as a way back. Before the first OTA, slot a needs the same firmware as slot b (`lk`, `tee`, `modem`, `scp`,
`sspm`, `gz`, `spmfw`, `mcupm`, `dpm`, `vcp`, `gpueb`, `ccu`, `apusys`, `pi_img`,
`mcf_ota`, `connsys_*`, `logo`, `tkv`, `pvmfw`). Not tested; get slot b working first.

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

### LED matrix

`matrix/` is a small app for the lights on the back, in Settings > System > LED matrix.
It plays the stock animations for notifications, incoming calls and the battery level
when a charger is connected. It needs the stock vendor and odm images, which hold the
HAL and the animations. To see what it does: `adb logcat -s LK7Matrix`.

Other apps can draw their own live animations with the user's permission.
[docs/LED_MATRIX.md](docs/LED_MATRIX.md) explains how, and how the matrix works.

Two demo apps come in one APK: **Matrix demo** plays animations, and **Matrix viewfinder**
shows the camera on the matrix and takes photos. They are not part of the ROM. To build
and install them, from the top of the source tree:

    source build/envsetup.sh
    breakfast LK7
    m LK7MatrixDemo
    adb install -r out/target/product/LK7/system/app/LK7MatrixDemo/LK7MatrixDemo.apk

They ask for permission when you open them. The matrix and "Animations from apps" must be
on in Settings > System > LED matrix.

The stock animations for music, games and the camera countdown are not used.

## Expected gaps

- **Fingerprint** needs a source patch, see step 2 of [Build](#build).
- **Transsion camera and audio extras.** The HALs are in vendor, but nothing in
  Lineage uses them.
- **Always-on display.** Stock uses its own app; the overlay points doze back at
  SystemUI, untested.
- Builds are signed with the public test keys, with verified boot disabled.

## If it does not boot

- `adb logcat` works early on userdebug builds. For a bootloop, check
  `/sys/fs/pstore` from recovery.
- Bootloader logo only: suspect vendor_boot or init_boot.
- Lineage animation forever: suspect system or HAL problems, get a logcat.
