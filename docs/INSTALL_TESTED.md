# The install that was tested

**To install the ROM, use [INSTALL.md](INSTALL.md).** This page is kept for reference. It has the
exact commands for one phone, with stock 16.3.0.165SP09 on slot b and an older version on slot a.
Don't follow it on a phone where that is different.

| Date | What was done |
|---|---|
| 2026-12-29 | all partitions copied with `dd`, from a rooted GSI that ran as a DSU |
| 2026-12-31 | the system images ran as a DSU on top of stock |
| 2026-12-31 | switched to slot a's recovery and back |
| 2027-01-01 | slot b used up its tries, and the phone went to slot a by itself |
| 2027-01-01 | `vbmeta_b` changed, stock started after a data reset, then Lineage was installed |
| 2027-01-02 | a newer build flashed over it without a wipe |

This wipes the phone. It needs an unlocked bootloader and `fastboot`. Tested on one phone, with
stock 16.3.0.165SP09 already on slot b.

Only `system`, `system_ext`, `product` and one flag in `vbmeta` change. Kernel, recovery, vendor
and firmware stay stock, so stock recovery and fastbootd keep working if Lineage does not start.

> **There is no button combination for fastboot.** Volume Up + Power opens recovery, and
> fastboot is reached from its menu or with `adb reboot bootloader`. Test
> [slot a as a way back](#slot-a-as-a-way-back) before you flash anything.

- Back up all partitions first, and keep a copy on another disk. `nvram`, `nvdata`, `persist`,
  `protect1/2` and `proinfo` exist only once for each phone.
- Never run `fastboot flashing lock` with changed images. It can brick the phone.
- Install to slot b and leave slot a alone. Its partition table points at the same data in super
  as slot b, with checksums for an older version, so its Android does not start.
- While slot a is active, do not use fastbootd, flash or delete partitions, or turn off
  verification. You would be changing slot b's data.
- Do not use `adb sideload` and do not install stock updates: they write to slot a.

## 1. Turn verification off

Make a copy of the stock `vbmeta_b` with flags 3 (verity and verification off):

    python3 - vbmeta_b.img vbmeta_b-off.img <<'EOF'
    import sys
    d = bytearray(open(sys.argv[1], 'rb').read())
    assert d[:4] == b'AVB0'
    d[123] = 3
    open(sys.argv[2], 'wb').write(d)
    EOF

`fastboot --disable-verity --disable-verification` does the same, but one version of fastboot
failed on it with "Failed to find AVB_MAGIC at offset: 0".

    adb reboot bootloader
    fastboot getvar current-slot                  # must say b
    fastboot set_active b                         # turns the fallback to slot a on
    fastboot flash vbmeta_b vbmeta_b-off.img
    fastboot reboot

Stock does not start with its old data after this. Recovery says "Can't load Android system";
choose "Factory data reset". Let stock start to its setup screen once. That shows that
the change works, and it marks slot b as good, so the bootloader stops counting its starts.

## 2. Install

Open recovery with Volume Up + Power and choose "Reboot to bootloader". Do not run
`set_active b` again here.

    fastboot getvar current-slot                  # must say b
    fastboot getvar slot-successful:b             # must say yes
    fastboot reboot fastboot
    fastboot getvar is-userspace                  # must say yes
    fastboot gsi wipe                             # "No GSI is installed" is fine

    for p in system system_ext product vendor odm odm_dlkm system_dlkm; do
        fastboot delete-logical-partition ${p}_b-cow
    done

    cd out/target/product/LK7
    fastboot flash system_b system.img
    fastboot flash system_ext_b system_ext.img
    fastboot flash product_b product.img
    fastboot reboot recovery

The `-cow` partitions are leftovers of an old stock update; without deleting them Lineage does
not fit. The `tr_*` partitions can stay. In recovery choose "Wipe data/factory reset", then
"Reboot system now".

## Installing a newer build

Go to fastbootd as in step 2, flash the same three images and run `fastboot reboot`. No wipe is
needed. Done on 2027-01-02, over a build from the day before.

## Slot a as a way back

Tested on one phone, with stock 16.3.0.165SP09. Yours may have something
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

The phone also switches to slot a by itself when slot b keeps failing. This was tested: after
`fastboot set_active b` slot b has 7 tries, every start uses one, also a start into fastboot or
recovery, and the next start after 0 goes to slot a.

- Android marks the slot as good each time it starts normally. A slot marked as good is not
  counted and never falls back. Run `fastboot set_active b` again right before flashing
  `vbmeta`, `boot`, `init_boot` or `vendor_boot`.
- `fastboot getvar` shows the values from when fastboot started. Run `fastboot reboot bootloader`
  to see new ones.
- Android on slot a does not start, and its restarts use up slot a's tries too. Refill both with
  `fastboot set_active a`, then `fastboot set_active b`.
- Do not let both slots run out. By the code the phone then only opens recovery, and may not get
  back to fastboot from there. Not tested.

## Back to stock

Not tested yet. Take the stock images out of the dump, and check that they are complete:

    for p in system_b system_ext_b product_b; do lpunpack --slot=1 -p $p super.img .; done

Then from the bootloader:

    fastboot getvar current-slot                  # must say b
    fastboot reboot fastboot
    fastboot flash system_b system_b.img
    fastboot flash system_ext_b system_ext_b.img
    fastboot flash product_b product_b.img
    fastboot reboot bootloader
    fastboot flash vbmeta_b vbmeta_b.img          # the unchanged one
    fastboot reboot recovery                      # wipe data, then reboot

## OTA updates

`mka bacon` makes an OTA zip, but installing it writes to slot a and switches to it, so
slot a's stock recovery is gone as a way back. Before the first OTA, slot a needs the same firmware as slot b (`lk`, `tee`, `modem`, `scp`,
`sspm`, `gz`, `spmfw`, `mcupm`, `dpm`, `vcp`, `gpueb`, `ccu`, `apusys`, `pi_img`,
`mcf_ota`, `connsys_*`, `logo`, `tkv`, `pvmfw`). Not tested; get slot b working first.
