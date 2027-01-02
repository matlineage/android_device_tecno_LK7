# Installing LineageOS on the Pova 8 Pro (LK7)

For any LK7, whatever its stock version and active slot. Read the whole page before you start.

These steps were written from one install that worked, on a phone with stock 16.3.0.165SP09 running
on slot b. [INSTALL_TESTED.md](INSTALL_TESTED.md) has the exact commands of that install. **Other
stock versions and slot a have not been tried.** If you are the first, you are testing.

## Warnings

**You can lose your data, and in the worst case the phone. Nobody else is responsible for that.**

- **Everything on the phone is wiped**, more than once.
- **Emergency calls have not been tested.** Don't rely on this as your only phone until you know
  that calls work with your carrier. VoLTE was tested with one carrier.
- **Only for the Tecno Pova 8 Pro, `TECNO-LK7`.** Other Pova models have different hardware.
- **Never lock the bootloader again** (`fastboot flashing lock`) while anything is changed. It can
  brick the phone. Going back to stock completely comes first.
- **There is no button combination for fastboot.** You get there from recovery, or with
  `adb reboot bootloader`. If recovery stops working too, there may be no way back.
- **Only flash `system`, `system_ext`, `product` and the changed `vbmeta`.** Never flash or erase
  other partitions, such as `lk`, `tee`, `preloader`, `modem`, `seccfg`, `nvram`, `nvdata`,
  `persist`, `protect1`, `protect2` or `proinfo`. Some of them hold the IMEI and calibration of your phone and exist
  only once.
- **Never flash files from another stock version than the one on your phone**, except the three
  Lineage images. Tecno's bootloader has protection against older firmware.
- **Don't flash while the wrong slot is active.** Both slots share the same storage for the system.
- **No stock updates and no `adb sideload` afterwards.** They write to the other slot. That includes
  the OTA zip that the build makes.
- **Less secure than stock.** Verified boot is off, the builds are signed with public test keys, and
  `adb root` works. Some banking and payment apps will refuse to run.

Stop when something looks different from what is written here. A phone that waits in recovery or
fastboot is fine; take your time. Fastboot restarts the phone by itself when nothing happens for a
while, which does no harm.

## What you need

- An unlocked bootloader, see [below](#unlocking-the-bootloader). Count on about two weeks of waiting.
- A computer with `adb`, `fastboot` and `python3`, and a good cable. The commands are for a Linux or
  macOS terminal.
- At least 20 GB of free space on the computer for the backup, and a second place to keep a copy.
- `system.img`, `system_ext.img` and `product.img`, from [your own build](../README.md#build) or from
  someone you trust. If there are checksums, compare them.
- At least 60% battery.

## Unlocking the bootloader

**This erases everything on the phone.** Save your photos, chats and two-factor codes first.

This is how it went on the tested phone, written down from memory afterwards. Tecno may handle it differently for other accounts,
regions or versions.

1. Open the developer options: tap the build number in the settings seven times.
2. Try to switch on "OEM unlocking" there. At first the phone does not allow it, and asks you to add
   a Tecno account instead. Add one.
3. Wait. It took roughly two weeks.
4. Try to switch on "OEM unlocking" again. Once that works, switch on USB debugging and run:

       adb reboot bootloader
       fastboot flashing unlock

5. The phone asks for confirmation. Press Volume Up or Volume Down within 5 seconds to unlock;
   without a button press it does nothing.
6. Check it, then restart. The phone starts its setup again, with everything erased:

       fastboot getvar unlocked                     # must say yes
       fastboot reboot

## 1. Prepare stock

1. Install all stock updates you want. This is the last chance. Then restart, and use the phone
   for a while so that the update can finish in the background.
2. Save anything new on the phone since unlocking somewhere else.
3. Remove your Google account from the phone, so that it does not ask for it if you go back.
4. Switch on USB debugging.
5. Write down what the phone says:

       adb shell getprop ro.product.device              # must be TECNO-LK7
       adb shell getprop ro.tran.bootimage.version      # the stock version
       adb shell getprop ro.boot.slot_suffix            # _a or _b

If the version is not 16.3.0.165SP09, read [STOCK_VERSIONS.md](STOCK_VERSIONS.md) too.

**Set the slot for the commands below**, and again in every new terminal window:

    slot=b

Put `a` there if the phone said `_a`. In zsh, which is the standard on macOS, also run this, or the
comments after the commands cause errors:

    setopt interactivecomments

Always use the slot that stock runs on. Never switch to the other one to follow a guide: it has an
older version, or nothing that starts.

## 2. Make a backup

Don't skip this. Without it there is no way back to stock, and a lost IMEI can't be restored.

Reading the partitions needs root. On the tested phone that was done without changing stock: a
generic system image (GSI) with root was started through
[DSU](https://developer.android.com/topic/dsu), which runs it next to stock until the next restart.
Once `adb root` works there:

    mkdir lk7_backup && cd lk7_backup
    adb root
    for p in $(adb shell ls /dev/block/by-name); do
        case $p in userdata|sdc) continue ;; esac        # your data, not needed
        echo $p
        adb exec-out "dd if=/dev/block/by-name/$p bs=4M 2>/dev/null" > $p.img
        size=$(adb shell blockdev --getsize64 /dev/block/by-name/$p)
        [ "$(wc -c < $p.img)" -eq "$size" ] || echo "INCOMPLETE: $p"
    done

This takes a while; `super` alone is 15 GB. Repeat anything that is reported as incomplete. Then
copy the folder to another disk.

**Keep it private.** It contains the IMEI of your phone. Never post it.

## 3. Check that fastboot works

This changes nothing. Restart the phone first, so that stock runs again.

    adb reboot bootloader
    fastboot getvar unlocked                     # must say yes
    fastboot getvar current-slot                 # must be the slot you wrote down
    fastboot reboot fastboot                     # another fastboot screen, takes a while
    fastboot getvar is-userspace                 # must say yes
    fastboot reboot

Stop if an answer is different.

Also try the way in without a working Android: switch the phone off, hold Volume Up + Power until
recovery opens, and choose "Reboot to bootloader". Write down the number at the top of recovery. Then
`fastboot reboot`.

## 4. Turn verification off

Without this the phone refuses the new system. Make a changed copy of the `vbmeta` **from your own
backup**:

    python3 - vbmeta_$slot.img vbmeta_$slot-off.img <<'EOF'
    import sys
    d = bytearray(open(sys.argv[1], 'rb').read())
    assert d[:4] == b'AVB0', 'not a vbmeta image'
    assert d[120:124] == bytes(4), 'this one is already changed'
    d[123] = 3
    open(sys.argv[2], 'wb').write(d)
    print('OK')
    EOF

Then flash it:

    adb reboot bootloader
    fastboot getvar current-slot                 # still the same slot?
    fastboot set_active $slot                    # allows the phone to fall back, see below
    fastboot flash vbmeta_$slot vbmeta_$slot-off.img
    fastboot reboot

Stock no longer starts with its old data. Recovery opens and says "Can't load Android system".
Check that the number at the top is the one from step 3 and choose "Factory data reset".

**Let stock start to its setup screen once.** That shows that the change works, and it makes the
phone trust this slot, which step 5 needs. Skip Wi-Fi, accounts and the screen lock.

If stock does not start after the reset, stop and undo the change:
`fastboot flash vbmeta_$slot vbmeta_$slot.img`, and then another factory data reset.

## 5. Install

Stock is gone after the first delete. Switch on USB debugging again, or open recovery with Volume Up +
Power and choose "Reboot to bootloader". Go to the folder with the three images.

    fastboot getvar current-slot                 # still the same slot?
    fastboot getvar slot-successful:$slot        # must say yes

If that says no, start stock once more. Don't run `set_active` here, it changes the answer to no.

    fastboot reboot fastboot
    fastboot getvar is-userspace                 # must say yes
    fastboot gsi wipe                            # "No GSI is installed" is fine

    for p in system system_ext product vendor odm odm_dlkm system_dlkm; do
        fastboot delete-logical-partition ${p}_$slot-cow
    done

    fastboot flash system_$slot system.img
    fastboot flash system_ext_$slot system_ext.img
    fastboot flash product_$slot product.img

- The `-cow` partitions are leftovers of a stock update. An error that one does not exist is fine.
  **Never delete a partition without `-cow` at the end.**
- Go on only when all three flashes say `OKAY`. If one fails, don't restart the phone; run that one
  again.
- "Not enough space": check that the `-cow` partitions are gone. Don't delete anything else.

Then:

    fastboot reboot recovery

Choose "Wipe data/factory reset", then "Reboot system now". The first start can take 10 minutes.

## 6. Check the phone

Calls in both directions first, then SMS, mobile data, fingerprint, the cameras, Wi-Fi and
Bluetooth. [After the first boot](../README.md#after-the-first-boot) explains the parts that need
special support. Please report what works, together with the stock version from step 1.

## Installing a newer build

No wipe is needed; that worked on the tested phone. Steps 1 to 4 are not needed again either.

    adb reboot bootloader
    fastboot getvar current-slot                 # the slot Lineage is on
    fastboot reboot fastboot
    fastboot getvar is-userspace                 # must say yes
    fastboot flash system_$slot system.img
    fastboot flash system_ext_$slot system_ext.img
    fastboot flash product_$slot product.img
    fastboot reboot

An app from the image that you also installed yourself keeps your copy, until you uninstall its
updates.

## If something goes wrong

| What you see | What to do |
|---|---|
| Lineage animation for more than 10 minutes, or the phone keeps restarting | hold Volume Up + Power until recovery opens, wipe data again and restart |
| Still does not start | `adb logcat -d > fail.txt` if adb works, then flash the three images again, or go back to stock |
| Recovery shows another number than in step 3 | the phone fell back to the other slot, see below |
| The phone does not react | hold Power for a long time, it restarts |
| `fastboot` waits for the phone | other cable or port; on Linux check the USB permissions |
| `Failed to find AVB_MAGIC` | use the changed file from step 4, not fastboot's `--disable-verity` options |

### The other slot

The phone has two slots, and each stock update goes to the one that is not in use. The other slot
therefore has an older version. Its Android usually can't start any more, because the newer version
uses the same storage, but its recovery may still work.

After `fastboot set_active` a slot gets 7 tries. Each start uses one, until Android starts normally.
After the last one the phone goes to the other slot by itself. If that happens:

1. Don't choose "Reboot system" or a factory reset there. Choose "Reboot to bootloader".
2. Run `fastboot set_active $slot`, which must say `OKAY`, and then `fastboot reboot recovery`.
3. Check that recovery shows the right number again, and go on from there.

**While the other slot is active, don't use fastbootd and don't flash or delete anything.**

This was tested on one phone. On yours the other slot may contain something else, or nothing that
starts. Don't switch to it just to try: if its first boot stage does not start, the phone may be
stuck for good.

## Back to stock

**Not tested yet.** It needs the backup from step 2. Take the stock images out of it; `lpunpack` comes
with Android's build tools. Use `--slot=0` for slot a and `--slot=1` for slot b:

    for p in system system_ext product; do
        lpunpack --slot=1 -p ${p}_$slot super.img .
    done

If `super.img` was copied from a phone that runs Lineage already, it has no stock images in it.

    fastboot getvar current-slot                 # the slot Lineage is on
    fastboot reboot fastboot
    fastboot getvar is-userspace                 # must say yes
    fastboot flash system_$slot system_$slot.img
    fastboot flash system_ext_$slot system_ext_$slot.img
    fastboot flash product_$slot product_$slot.img
    fastboot reboot bootloader
    fastboot flash vbmeta_$slot vbmeta_$slot.img     # the unchanged one
    fastboot reboot recovery                         # wipe data, then restart

Let stock start and check it before you think about locking the bootloader. Locking was never tried
on this phone.

## What was tested

| | |
|---|---|
| Steps 2 to 5 on slot b, stock 16.3.0.165SP09 | done on one phone; the commands here are a generic version of them |
| Newer build without a wipe | done |
| Falling back to the other slot and returning | done |
| The same on slot a | not tested |
| Other stock versions | not tested |
| Back to stock, OTA updates, locking | not tested |
| `init_boot`, `vendor_boot` and recovery from this tree | not tested, and not part of this guide |
