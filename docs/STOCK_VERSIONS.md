# Stock versions

Tecno keeps updating the stock software. This page explains what that means for a phone with a
newer version, and how to move this tree to one.

This tree is based on **16.3.0.165SP09**, and that is the only version the ROM has run on.

## Can one build be used on phones with a newer version?

Probably yes, but nobody has tried it. The install steps only replace `system`, `system_ext` and
`product`. The kernel, vendor and firmware stay as they are on the phone, so a phone with a newer
version keeps its newer ones. The dump of 165SP09 is then only needed to build.

| Situation | Expectation |
|---|---|
| Newer stock, install only the three images | should work if the vendor side did not change much; not tested |
| Newer stock, based on a newer Android version | less certain, compare the versions first |
| Newer stock, also flash vendor, boot or firmware from the 165SP09 dump | **don't** |
| Newer stock, install the OTA zip of this tree | **don't**, it contains the kernel, vendor and odm of 165SP09 |
| Older stock | update to 165SP09 or newer first |

Only share the three images, not the OTA zip, and say which stock version they were built from
and tested on.

### Why it should work

Android is made so that a newer system works with an older vendor. Most of the ROM uses only those
standard interfaces. These parts use Tecno's or MediaTek's own, so they are the first to break:

| Part | Depends on |
|---|---|
| Fingerprint | Tecno's fingerprint HAL, `/proc/fingerprint_status`, the layer name that MediaTek's composer looks for |
| VoLTE | MediaTek's IMS apps come from the 165SP09 system_ext, the radio HAL and modem from the phone |
| Tecno Camera | the app comes from 165SP09, the camera driver from the phone |
| Aperture at 2x | Tecno's `transsioncameramode` and the camera settings in odm |
| LED matrix | Tecno's LED HAL and the animations in `/odm/etc/led` |
| Tap to wake, camera button | the touch and key drivers in the kernel |

For one update this was checked. The vendor and odm images of 16.3.0.160 (October 2026) and
16.3.0.165 (December 2026) were compared, without running the ROM on 160:

- The same in both: the list of interfaces (`vintf`), the security policy, the fingerprint HAL, the
  LED HAL with its animations, and the camera settings that Aperture at 2x uses.
- Different: 88 of 2233 files in vendor and 61 of 1494 in odm. The modem libraries (`libmtk-ril.so`
  and two others) are among them, so VoLTE needs the most attention. So are 40 files for the
  secure part of the processor, which is a reason not to mix vendor and firmware versions.

### Why not to go back to an older version

- Tecno's bootloader has its own protection against older firmware (`anti_rollback_ver` and
  `[ANTI_ROLLBACK]` in `lk` and in the preloader). What it does on a failed check was not tried.
  In the worst case the phone no longer starts.
- Vendor, kernel and firmware belong together. Replacing only some of them can break the modem,
  fingerprint or encryption.
- With an older security patch level Android may refuse its own encryption keys, and then the data
  has to be wiped.

## Installing on a newer version

Read [Flash](../README.md#flash) first. What is different:

1. Install all stock updates before unlocking or changing anything. Once Lineage is
   installed, don't install stock updates any more: they write to the other slot.
2. Write down the version and the active slot while stock still runs:

       adb shell getprop ro.tran.bootimage.version
       adb shell getprop ro.vendor.build.security_patch
       adb shell getprop ro.boot.slot_suffix

3. **The active slot may be a.** Every stock update switches to the other slot. The install steps
   are written for a phone that runs on slot b. On slot a, every `a` and `b` in them has to be
   swapped. That was never tested. Don't switch to slot b to follow the steps as they are: that
   slot has the older version.
4. Make a backup of all partitions of this phone. Use its own `vbmeta` for the step that turns
   verification off, and its own images to go back to stock. The ones from the 165SP09 dump
   belong to another version.
5. Afterwards check everything in the table above, and calls first.

If something does not work, please report the version from step 2 with it.

## Moving the tree to a newer version

Not needed for every update. Good reasons are something that breaks on the newer version, a new
Android version, or wanting the newer IMS or camera app.

### 1. Get the images

All partitions of a phone on the new version, as image files with `_a` or `_b` in the name, like
the dump that `extract-blobs.py --images` takes. With a rooted phone that still has the stock
system, `extract-blobs.py --adb` reads what the build needs, but not the firmware.

A phone that already runs this ROM can't be updated to get them. It takes another phone or a stock
firmware package for exactly this model. Keep the images of the old version.

### 2. Compare them with the old version

Get both versions into their own folder. The script warns that the new images are not known, which
is expected here.

    cd device/tecno/LK7
    ./extract-blobs.py --images ~/old_dump --slot b --no-ims -o ~/cmp/old
    ./extract-blobs.py --images ~/new_dump --slot a --no-ims -o ~/cmp/new    # the slot it ran on

    cd ~/cmp
    for v in old new; do for p in vendor odm; do
        fsck.erofs --extract=$v/$p $v/images/$p.img
    done; done

Then look at the parts that matter. No output means that nothing changed:

    diff -rq --no-dereference old/vendor new/vendor | grep -E 'etc/vintf|etc/selinux|fingerprint|tranled|ril|radio'
    diff -rq --no-dereference old/odm new/odm | grep -E 'etc/led|camera/(tran_project|jsonparams)|vintf|fingerprint'

| Changed | What to check |
|---|---|
| `etc/vintf` | compare the files: a removed interface or a new version number needs work |
| `etc/selinux/plat_sepolicy_vers.txt` | the vendor is based on a newer Android; `PRODUCT_SHIPPING_API_LEVEL`, the VNDK version and more have to change |
| fingerprint | the patch in `patches/`, and the sensor position in the overlay |
| `ril`, `radio` | VoLTE, SMS and mobile data |
| `tranled`, `etc/led` | the LED matrix |
| camera files | the limits and modes described in the README under Aperture and the stock camera |

### 3. Change the tree

| File | What |
|---|---|
| `known-images.sha256` | replace the checksums and the version in the comments; the script accepts one version at a time |
| `lineage_LK7.mk` | `BuildDesc` and `BuildFingerprint` |
| `device.mk` | `BOOT_SECURITY_PATCH` and `VENDOR_SECURITY_PATCH` |
| `BoardConfig.mk` | the rollback indexes (now 7), if `avbtool info_image --image vbmeta_a.img` shows other ones |
| `init/fstab.mt6878` | compare with the one in the new `vendor_boot` |
| `README.md` and this page | the version, and what was tested on it |

The checksums are in `SHA256SUMS` in the output folder after running `extract-blobs.py` with the
options you build with. It does not list `system_ext` and `tr_product`, because those images are not
kept; run `sha256sum` on them.

`patch_camera.py` stops with an error if Tecno changed the code it patches. Build without
`--camera` until that is solved.

Put a tag on the last commit for the old version, so that it can still be built:

    git tag stock-16.3.0.165SP09

### 4. Test

On a phone that has the new version: start, calls in both directions, SMS, mobile data,
fingerprint, all cameras, 2x, LED matrix, Bluetooth, Wi-Fi and hotspot, GPS, NFC, tap to wake and
the camera button. Add the result here:

| Stock version | Security patch of vendor | Kernel | ROM |
|---|---|---|---|
| 16.3.0.160 | 2026-10-05 | not checked | never installed, vendor and odm compared only |
| 16.3.0.165SP09 | 2026-11-05 | `6.1.157-android14-11` | works, see the README |
