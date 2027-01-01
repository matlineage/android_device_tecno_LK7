#!/usr/bin/env python3
#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#
"""Collect the stock images the LK7 device tree builds against.

Two sources are supported:

  adb     a connected LK7 with root (adbd root, or a working "su")
  images  a directory with a firmware dump: <partition>_<slot>.img or
          <partition>.img files, plus super.img or the unpacked logical
          partitions

The phone is only ever read from. Nothing is written to it, and it is not
rebooted. Only python3 is needed (and adb for the adb source); "lz4" is used
when it is installed because it is faster than the built-in decoder. fsck.erofs
from erofs-utils 1.5 or newer is needed too, except with --no-ims and without
--camera. --camera also needs java, and baksmali and smali, which are taken from
the source tree when they are not installed.
"""

import argparse
import hashlib
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

import patch_camera

DEVICE = "LK7"
VENDOR = "tecno"
SCRIPT_DIR = Path(__file__).resolve().parent
KNOWN_HASHES = SCRIPT_DIR / "known-images.sha256"

# Physical partitions the build uses
PHYSICAL = ["vendor_boot", "boot", "dtbo"]
# Logical partitions (inside super) the build uses
LOGICAL = ["vendor", "odm", "vendor_dlkm", "odm_dlkm", "system_dlkm"]
# Not used by the build, handy to go back to stock
RESTORE = ["init_boot", "vbmeta", "vbmeta_system", "vbmeta_vendor"]

# VoLTE and VoWiFi (not with --no-ims), taken out of the stock system_ext
IMS_IMAGE = "system_ext"
IMS_BOOT_JARS = ["mediatek-ims-base", "mediatek-telephony-base"]
IMS_JARS = IMS_BOOT_JARS + ["mediatek-ims-extension-plugin"]
IMS_APPS = ["ImsService", "MtkGbaService", "MtkTelephonyAssist"]
IMS_FILES = [f"framework/{jar}.jar" for jar in IMS_JARS] + [
    f"priv-app/{app}/{app}.apk" for app in IMS_APPS
]

# Tecno's camera app (only with --camera): partition, path
CAMERA_APP = (IMS_IMAGE, "app/TranssionCamera/TranssionCamera.apk")
CAMERA_OVERLAY = ("tr_product", "overlay/TranCamera_Overlay_LK7_OP_ui5.apk")
# For panorama with the back and front camera
CAMERA_LIBS = ["lib64/libpanorama.so", "lib64/libwideselfie.so"]
CAMERA_FILES = [CAMERA_APP, CAMERA_OVERLAY] + [("tr_product", lib) for lib in CAMERA_LIBS]

CHUNK = 4 * 1024 * 1024
SPARSE_MAGIC = 0xED26FF3A


class Error(Exception):
    pass


def info(msg):
    print(msg, flush=True)


def warn(msg):
    print(f"WARNING: {msg}", file=sys.stderr, flush=True)


def human(size):
    return f"{size / 1048576:.1f} MiB"


# --------------------------------------------------------------------------
# super.img (liblp metadata)
# --------------------------------------------------------------------------


class SuperImage:
    GEOMETRY_MAGIC = 0x616C4467
    HEADER_MAGIC = 0x414C5030

    def __init__(self, path):
        self.path = path
        self.file = open(path, "rb")
        if struct.unpack("<I", self._read(0, 4))[0] == SPARSE_MAGIC:
            raise Error(
                f"{path} is a sparse image, convert it first:\n"
                f"    simg2img {path} super.raw.img"
            )
        for offset in (4096, 8192):  # primary and backup geometry
            magic, _, _, max_size, slots, _ = struct.unpack(
                "<II32sIII", self._read(offset, 52)
            )
            if magic == self.GEOMETRY_MAGIC:
                self.metadata_max_size, self.slots = max_size, slots
                return
        raise Error(f"{path} is not a super image")

    def _read(self, offset, size):
        self.file.seek(offset)
        data = self.file.read(size)
        if len(data) != size:
            raise Error(f"{self.path} is truncated at offset {offset + len(data)}")
        return data

    def partitions(self, slot):
        """{name: [(sectors, target type, target data)]} for a metadata slot."""
        primary = 4096 * 3 + self.metadata_max_size * slot
        backup = primary + self.metadata_max_size * self.slots
        for base in (primary, backup):
            result = self._parse(base)
            if result is not None:
                return result
        raise Error(f"{self.path}: no valid metadata for slot {slot}")

    def _parse(self, base):
        header = self._read(base, 128)
        magic, _, _, header_size = struct.unpack_from("<IHHI", header)
        if magic != self.HEADER_MAGIC or not 128 <= header_size <= 4096:
            return None
        header = bytearray(self._read(base, header_size))
        header_sum = bytes(header[12:44])
        header[12:44] = bytes(32)
        if hashlib.sha256(header).digest() != header_sum:
            return None
        tables_size = struct.unpack_from("<I", header, 44)[0]
        tables_sum = bytes(header[48:80])
        if tables_size > self.metadata_max_size:
            return None
        tables = self._read(base + header_size, tables_size)
        if hashlib.sha256(tables).digest() != tables_sum:
            return None

        part_off, part_num, part_size = struct.unpack_from("<III", header, 80)
        ext_off, _, ext_size = struct.unpack_from("<III", header, 92)
        result = {}
        for i in range(part_num):
            name, _, first, count, _ = struct.unpack_from(
                "<36sIIII", tables, part_off + i * part_size
            )
            extents = []
            for j in range(first, first + count):
                sectors, kind, data, source = struct.unpack_from(
                    "<QIQI", tables, ext_off + j * ext_size
                )
                if kind == 0 and source != 0:
                    raise Error("super spans several block devices, not supported")
                extents.append((sectors, kind, data))
            result[name.rstrip(b"\0").decode()] = extents
        return result

    def chunks(self, extents):
        for sectors, kind, data in extents:
            left = sectors * 512
            if kind == 0:
                self.file.seek(data * 512)
            while left:
                size = min(left, CHUNK)
                buf = self.file.read(size) if kind == 0 else bytes(size)
                if len(buf) != size:
                    raise Error(f"{self.path} is truncated")
                yield buf
                left -= size


# --------------------------------------------------------------------------
# Sources
# --------------------------------------------------------------------------


def write_stream(chunks, dest):
    """Write chunks to dest and return (size, sha256)."""
    digest, size = hashlib.sha256(), 0
    with open(dest, "wb") as out:
        for buf in chunks:
            out.write(buf)
            digest.update(buf)
            size += len(buf)
    return size, digest.hexdigest()


def file_chunks(path):
    with open(path, "rb") as f:
        while True:
            buf = f.read(CHUNK)
            if not buf:
                return
            yield buf


class ImagesSource:
    def __init__(self, directory, slot):
        self.dir = Path(directory).expanduser()
        if not self.dir.is_dir():
            raise Error(f"{self.dir} is not a directory")
        self.super = None
        super_path = self.dir / "super.img"
        if super_path.is_file():
            self.super = SuperImage(super_path)
        self.slot = slot or self._guess_slot()
        self.logical = {}
        if self.super:
            self.logical = self.super.partitions("ab".index(self.slot))
        self.description = f"images in {self.dir.name}, slot {self.slot}"

    def _guess_slot(self):
        slots = [s for s in "ab" if (self.dir / f"boot_{s}.img").is_file()]
        if len(slots) == 2:
            if not sys.stdin.isatty():
                raise Error("the dump has both slots, choose one with --slot a|b")
            while True:
                answer = input(
                    "The dump has both slots. Use the one the phone was running "
                    "(ro.boot.slot_suffix) [a/b]: "
                ).strip().lower()
                if answer in ("a", "b"):
                    return answer
        return slots[0] if slots else "a"

    def fetch(self, name, dest):
        for candidate in (f"{name}_{self.slot}.img", f"{name}.img"):
            path = self.dir / candidate
            if path.is_file():
                with open(path, "rb") as f:
                    if f.read(4) == struct.pack("<I", SPARSE_MAGIC):
                        raise Error(f"{path} is sparse, convert it with simg2img")
                return write_stream(file_chunks(path), dest)
        for candidate in (f"{name}_{self.slot}", name):
            if self.logical.get(candidate):
                return write_stream(
                    self.super.chunks(self.logical[candidate]), dest
                )
        raise Error(f"{name} (slot {self.slot}) not found in {self.dir}")


class AdbSource:
    def __init__(self, serial, slot):
        if not shutil.which("adb"):
            raise Error("adb is not installed")
        self.adb = ["adb"] + (["-s", serial] if serial else [])
        state = subprocess.run(
            self.adb + ["get-state"], capture_output=True, text=True
        )
        if state.returncode or state.stdout.strip() != "device":
            raise Error(
                "no usable device: " + (state.stderr or state.stdout).strip()
            )
        self.su = False
        if self._shell("id -u").strip() != "0":
            self.su = True
            if self._shell("id -u").strip() != "0":
                raise Error(
                    "reading partitions needs root: enable rooted debugging and "
                    "run 'adb root', or grant 'su' to the shell"
                )
        if self._shell("getprop ro.board.platform").strip() != "mt6878":
            raise Error("the connected device is not an MT6878 phone")
        names = self._shell(
            "getprop ro.product.vendor.device; getprop ro.product.device"
        )
        if DEVICE not in names:
            warn(f"device identifies as {names.split()}, expected TECNO-{DEVICE}")
        active = self._shell("getprop ro.boot.slot_suffix").strip().lstrip("_")
        self.slot = slot or active
        if self.slot not in ("a", "b"):
            raise Error("cannot tell the active slot, pass --slot")
        if self.slot != active:
            warn(f"reading slot {self.slot}, but the phone runs slot {active}")
        self.description = f"adb, slot {self.slot}"

    def _command(self, command):
        return f"su -c '{command}'" if self.su else command

    def _shell(self, command):
        result = subprocess.run(
            self.adb + ["shell", self._command(command)],
            capture_output=True,
            text=True,
        )
        return result.stdout

    def fetch(self, name, dest):
        node = None
        for path in (
            f"/dev/block/mapper/{name}_{self.slot}",
            f"/dev/block/by-name/{name}_{self.slot}",
        ):
            if self._shell(f"[ -b {path} ] && echo yes").strip() == "yes":
                node = path
                break
        if not node:
            raise Error(f"{name}_{self.slot} is not available on the device")
        expected = int(self._shell(f"blockdev --getsize64 {node}").strip())
        proc = subprocess.Popen(
            self.adb
            + ["exec-out", self._command(f"dd if={node} bs=1048576 2>/dev/null")],
            stdout=subprocess.PIPE,
        )
        size, digest = write_stream(
            iter(lambda: proc.stdout.read(CHUNK), b""), dest
        )
        if proc.wait() or size != expected:
            raise Error(f"{name}: got {size} of {expected} bytes")
        remote = self._shell(f"sha256sum {node}").split()
        if not remote or remote[0] != digest:
            raise Error(f"{name}: checksum differs from the device, try again")
        return size, digest


# --------------------------------------------------------------------------
# vendor_boot: dtb and kernel modules
# --------------------------------------------------------------------------


def lz4_block(src, history):
    """Decode one raw LZ4 block, appending to and returning the output."""
    out, pos, end = history, 0, len(src)
    while pos < end:
        token = src[pos]
        pos += 1
        length = token >> 4
        if length == 15:
            while True:
                byte = src[pos]
                pos += 1
                length += byte
                if byte != 255:
                    break
        out += src[pos : pos + length]
        pos += length
        if pos >= end:
            break
        offset = src[pos] | src[pos + 1] << 8
        pos += 2
        if not 0 < offset <= len(out):
            raise Error("corrupt LZ4 data")
        length = token & 15
        if length == 15:
            while True:
                byte = src[pos]
                pos += 1
                length += byte
                if byte != 255:
                    break
        length += 4
        start = len(out) - offset
        if offset >= length:
            out += out[start : start + length]
        else:
            pattern = bytes(out[start:])
            out += (pattern * (length // offset + 1))[:length]
    return out


def lz4_legacy(data):
    if shutil.which("lz4"):
        result = subprocess.run(
            ["lz4", "-dc"], input=data, stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
        )
        if result.returncode == 0:
            return result.stdout
    out, pos = [], 4
    while pos + 4 <= len(data):
        size = struct.unpack_from("<I", data, pos)[0]
        pos += 4
        if size == 0x184C2102:  # concatenated stream
            continue
        if size == 0 or pos + size > len(data):
            break
        out.append(bytes(lz4_block(data[pos : pos + size], bytearray())))
        pos += size
    return b"".join(out)


def cpio_files(data):
    """Yield (name, contents) for the regular files of a newc archive."""
    pos = 0
    while pos + 110 <= len(data):
        if data[pos : pos + 6] not in (b"070701", b"070702"):
            raise Error("unexpected data in the vendor ramdisk")
        fields = [int(data[pos + 6 + i * 8 : pos + 14 + i * 8], 16) for i in range(13)]
        mode, size, name_size = fields[1], fields[6], fields[11]
        name = data[pos + 110 : pos + 110 + name_size - 1].decode()
        start = (pos + 110 + name_size + 3) & ~3
        if name == "TRAILER!!!":
            return
        if mode & 0o170000 == 0o100000:
            yield name, data[start : start + size]
        pos = (start + size + 3) & ~3


def unpack_vendor_boot(path):
    """Return (dtb, {module: contents}, {load list name: contents})."""
    data = path.read_bytes()
    if data[:8] != b"VNDRBOOT":
        raise Error(f"{path.name} is not a vendor_boot image")
    version, page = struct.unpack_from("<II", data, 8)
    if version != 4:
        raise Error(f"vendor_boot header version is {version}, expected 4")
    ramdisk_size = struct.unpack_from("<I", data, 24)[0]
    header_size, dtb_size = struct.unpack_from("<II", data, 2096)
    table_size, table_num, table_entry = struct.unpack_from("<III", data, 2112)

    def align(value):
        return (value + page - 1) // page * page

    ramdisk_start = align(header_size)
    dtb_start = ramdisk_start + align(ramdisk_size)
    table_start = dtb_start + align(dtb_size)
    dtb = data[dtb_start : dtb_start + dtb_size]
    # Stock wraps the dtb in a DTBO-style table. It is kept as is, that is what
    # the bootloader expects.
    if dtb[:4] not in (b"\xd7\xb7\xab\x1e", b"\xd0\x0d\xfe\xed"):
        raise Error("no device tree blob in vendor_boot")

    modules, lists = {}, {}
    for i in range(table_num):
        size, offset, _ = struct.unpack_from(
            "<III", data, table_start + i * table_entry
        )
        ramdisk = data[ramdisk_start + offset : ramdisk_start + offset + size]
        if ramdisk[:4] != b"\x02\x21\x4c\x18":
            raise Error("vendor ramdisk is not LZ4 (legacy) compressed")
        for name, contents in cpio_files(lz4_legacy(ramdisk)):
            if not name.startswith("lib/modules/"):
                continue
            base = os.path.basename(name)
            if base.endswith(".ko"):
                modules[base] = contents
            elif base in ("modules.load", "modules.load.recovery"):
                lists[base] = contents
    for name in ("modules.load", "modules.load.recovery"):
        if name not in lists:
            raise Error(f"{name} is missing from vendor_boot")
        wanted = {os.path.basename(m) for m in lists[name].decode().split()}
        missing = sorted(wanted - modules.keys())
        if missing:
            raise Error(f"{name} lists modules that are not there: {missing}")
    return dtb, modules, lists


# --------------------------------------------------------------------------
# Output
# --------------------------------------------------------------------------


def check_image(name, path):
    """Catch wrong or damaged images before they reach a build."""
    magics = {
        "boot": (0, b"ANDROID!"),
        "init_boot": (0, b"ANDROID!"),
        "vendor_boot": (0, b"VNDRBOOT"),
        "dtbo": (0, b"\xd7\xb7\xab\x1e"),
        "vbmeta": (0, b"AVB0"),
        "vbmeta_system": (0, b"AVB0"),
        "vbmeta_vendor": (0, b"AVB0"),
    }
    offset, magic = magics.get(name, (1024, b"\xe2\xe1\xf5\xe0"))  # erofs
    with open(path, "rb") as f:
        f.seek(offset)
        if f.read(len(magic)) != magic:
            raise Error(f"{name} does not look like a {name} image")
        if name.startswith("vbmeta"):
            return
        f.seek(-64, os.SEEK_END)
        if f.read(4) != b"AVBf":
            raise Error(f"{name} has no AVB footer, is it truncated?")


def erofs_usage():
    usage = subprocess.run(["fsck.erofs", "--help"], capture_output=True, text=True)
    return usage.stdout + usage.stderr


def check_erofs_tool():
    hint = "(not needed with --no-ims and without --camera)"
    if not shutil.which("fsck.erofs"):
        raise Error(f"fsck.erofs is missing, install erofs-utils {hint}")
    if "--extract" not in erofs_usage():
        raise Error(f"erofs-utils 1.5 or newer is needed {hint}")


def unpack_erofs(image, dest, only=()):
    """Unpack an image, or just the files "only" if the tool can do that."""
    if not only or "--path=" not in erofs_usage():
        only = [""]
    for name in only:
        target = dest / name
        target.parent.mkdir(parents=True, exist_ok=True)
        command = ["fsck.erofs", f"--extract={target}", "--no-preserve"]
        if name:
            command.append(f"--path=/{name}")
        result = subprocess.run(command + [str(image)], capture_output=True, text=True)
        if result.returncode:
            raise Error(f"cannot unpack {image.stem}: {result.stderr.strip()[-500:]}")


def smali_tools():
    """The commands for baksmali and smali, installed or from the source tree."""
    tree = SCRIPT_DIR.parents[2]
    java = shutil.which("java") or tree / "prebuilts/jdk/jdk21/linux-x86/bin/java"
    commands = []
    for tool in ("baksmali", "smali"):
        jar = tree / f"prebuilts/extract-tools/common/smali/{tool}.jar"
        if shutil.which(tool):
            commands.append([tool])
        elif jar.is_file() and Path(java).is_file():
            commands.append([str(java), "-jar", str(jar)])
        else:
            raise Error(f"{tool} or java is missing (not needed without --camera)")
    return commands


def extract_ims(unpacked, work):
    """Take the IMS files out of the unpacked system_ext, define build modules."""
    ims = work / "ims"
    for name in IMS_FILES:
        source = unpacked / name
        if not source.is_file():
            raise Error(f"{IMS_IMAGE} has no {name}, is this the stock image? "
                "Use --no-ims to go without VoLTE.")
        with zipfile.ZipFile(source) as archive:
            if archive.testzip() or "classes.dex" not in archive.namelist():
                raise Error(f"{IMS_IMAGE}/{name} is damaged")
        (ims / name).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source, ims / name)

    blueprint = [IMS_BP_HEADER.format(vendor=VENDOR, device=DEVICE)]
    for jar in IMS_JARS:
        extra = "    use_generic_config: true,\n" if jar in IMS_BOOT_JARS else ""
        blueprint.append(IMS_BP_JAR.format(name=jar, vendor=VENDOR, extra=extra))
    for app in IMS_APPS:
        blueprint.append(IMS_BP_APP.format(name=app, vendor=VENDOR))
    (ims / "Android.bp").write_text("\n".join(blueprint))
    (ims / "ims-vendor.mk").write_text(
        IMS_MK.format(
            vendor=VENDOR,
            device=DEVICE,
            packages=" \\\n    ".join(IMS_JARS + IMS_APPS),
            boot_jars=" \\\n    ".join(f"system_ext:{j}" for j in IMS_BOOT_JARS),
        )
    )


def extract_camera(unpacked, work, partition, name):
    """Take one of the camera files out of an unpacked partition."""
    source = unpacked / name
    if not source.is_file():
        raise Error(f"{partition} has no {name}, is this the stock image?")
    if source.suffix == ".so":
        with open(source, "rb") as library:
            damaged = library.read(4) != b"\x7fELF"
    else:
        with zipfile.ZipFile(source) as archive:
            damaged = archive.testzip() or "resources.arsc" not in archive.namelist()
    if damaged:
        raise Error(f"{partition}/{name} is damaged")
    camera = work / "camera"
    camera.mkdir(exist_ok=True)
    if name == CAMERA_APP[1]:
        try:
            patch_camera.patch_apk(source, camera / source.name, *smali_tools())
        except (patch_camera.PatchError, subprocess.CalledProcessError) as e:
            raise Error(f"cannot patch {source.name}: {e}") from e
    else:
        shutil.copyfile(source, camera / source.name)


def write_camera_modules(work):
    names = {
        "vendor": VENDOR,
        "device": DEVICE,
        "app": Path(CAMERA_APP[1]).stem,
        "overlay": Path(CAMERA_OVERLAY[1]).stem,
    }
    libs = [Path(lib).stem for lib in CAMERA_LIBS]
    blueprint = [CAMERA_BP.format(**names)]
    blueprint += [CAMERA_BP_LIB.format(name=lib, vendor=VENDOR) for lib in libs]
    (work / "camera/Android.bp").write_text("\n".join(blueprint))
    packages = " \\\n    ".join([names["app"], names["overlay"]] + libs)
    (work / "camera/camera-vendor.mk").write_text(
        CAMERA_MK.format(vendor=VENDOR, device=DEVICE, packages=packages)
    )


# The app is signed with the platform key, because patching it breaks Tecno's
# signature. Like that one, it makes the app a platform_app. Only those may use
# MediaTek's background service for photos.
CAMERA_BP = """\
// Automatically generated by device/{vendor}/{device}/extract-blobs.py

soong_namespace {{
}}

android_app_import {{
    name: "{app}",
    owner: "{vendor}",
    apk: "{app}.apk",
    certificate: "platform",
    dex_preopt: {{
        enabled: false,
    }},
    privileged: true,
    system_ext_specific: true,
}}

prebuilt_overlay {{
    name: "{overlay}",
    owner: "{vendor}",
    src: "{overlay}.apk",
    filename_from_src: true,
    product_specific: true,
}}
"""

CAMERA_BP_LIB = """\
cc_prebuilt_library_shared {{
    name: "{name}",
    owner: "{vendor}",
    srcs: ["{name}.so"],
    shared_libs: [
        "libc",
        "libdl",
        "liblog",
        "libm",
        "libz",
    ],
    compile_multilib: "64",
    strip: {{
        none: true,
    }},
    system_ext_specific: true,
}}
"""

CAMERA_MK = """\
# Automatically generated by device/{vendor}/{device}/extract-blobs.py

PRODUCT_SOONG_NAMESPACES += \\
    vendor/{vendor}/{device}/camera

PRODUCT_PACKAGES += \\
    {packages}
"""

IMS_BP_HEADER = """\
// Automatically generated by device/{vendor}/{device}/extract-blobs.py

soong_namespace {{
}}
"""

IMS_BP_JAR = """\
dex_import {{
    name: "{name}",
    owner: "{vendor}",
    jars: ["framework/{name}.jar"],
{extra}    system_ext_specific: true,
}}
"""

IMS_BP_APP = """\
android_app_import {{
    name: "{name}",
    owner: "{vendor}",
    apk: "priv-app/{name}/{name}.apk",
    certificate: "platform",
    dex_preopt: {{
        enabled: false,
    }},
    privileged: true,
    system_ext_specific: true,
}}
"""

IMS_MK = """\
# Automatically generated by device/{vendor}/{device}/extract-blobs.py

PRODUCT_SOONG_NAMESPACES += \\
    vendor/{vendor}/{device}/ims

PRODUCT_PACKAGES += \\
    {packages}

PRODUCT_BOOT_JARS += \\
    {boot_jars}
"""


BOARD_CONFIG = """\
# Automatically generated by device/{vendor}/{device}/extract-blobs.py

VENDOR_BLOBS_PATH := vendor/{vendor}/{device}

BOARD_PREBUILT_BOOTIMAGE := $(VENDOR_BLOBS_PATH)/images/boot.img
BOARD_PREBUILT_DTBOIMAGE := $(VENDOR_BLOBS_PATH)/images/dtbo.img
BOARD_PREBUILT_DTBIMAGE_DIR := $(VENDOR_BLOBS_PATH)/dtb

BOARD_PREBUILT_VENDORIMAGE := $(VENDOR_BLOBS_PATH)/images/vendor.img
BOARD_PREBUILT_ODMIMAGE := $(VENDOR_BLOBS_PATH)/images/odm.img
BOARD_PREBUILT_VENDOR_DLKMIMAGE := $(VENDOR_BLOBS_PATH)/images/vendor_dlkm.img
BOARD_PREBUILT_ODM_DLKMIMAGE := $(VENDOR_BLOBS_PATH)/images/odm_dlkm.img
BOARD_PREBUILT_SYSTEM_DLKMIMAGE := $(VENDOR_BLOBS_PATH)/images/system_dlkm.img

BOARD_VENDOR_RAMDISK_KERNEL_MODULES := $(wildcard $(VENDOR_BLOBS_PATH)/modules/*.ko)
BOARD_VENDOR_RAMDISK_KERNEL_MODULES_LOAD := $(strip $(shell cat $(VENDOR_BLOBS_PATH)/modules.load))
BOARD_VENDOR_RAMDISK_RECOVERY_KERNEL_MODULES_LOAD := $(strip $(shell cat $(VENDOR_BLOBS_PATH)/modules.load.recovery))
"""

VENDOR_MK = """\
# Automatically generated by device/{vendor}/{device}/extract-blobs.py

# Everything stock is consumed as whole images, see BoardConfigVendor.mk.
"""


def known_hashes():
    result = {}
    if KNOWN_HASHES.is_file():
        for line in KNOWN_HASHES.read_text().splitlines():
            if line and not line.startswith("#"):
                digest, name = line.split()
                result[name] = digest
    return result


def extract(source, output, with_restore, with_ims, with_camera):
    needed = PHYSICAL + LOGICAL + (RESTORE if with_restore else [])
    if with_ims or with_camera:
        needed.append(IMS_IMAGE)
    if with_camera:
        needed.append(CAMERA_OVERLAY[0])
    known, digests, unknown = known_hashes(), {}, []
    output.parent.mkdir(parents=True, exist_ok=True)

    # Work in a temporary directory so a failed run never leaves a half-written
    # vendor tree behind.
    work = Path(tempfile.mkdtemp(prefix=f".{output.name}.", dir=output.parent))
    try:
        for sub in ("images", "stock", "dtb", "modules"):
            (work / sub).mkdir()
        for name in needed:
            used = name in LOGICAL or name in ("boot", "dtbo")
            dest = work / ("images" if used else "stock") / f"{name}.img"
            size, digest = source.fetch(name, dest)
            check_image(name, dest)
            digests[str(dest.relative_to(work))] = digest
            if known.get(name) == digest:
                note = "known"
            else:
                note = "not in known-images.sha256"
                unknown.append(name)
            info(f"  {name:<14} {human(size):>11}  {digest[:16]}  {note}")
            if name == "vendor_boot":
                dtb, modules, lists = unpack_vendor_boot(dest)
                (work / "dtb/lk7.dtb").write_bytes(dtb)
                for item, contents in modules.items():
                    (work / "modules" / item).write_bytes(contents)
                for item, contents in lists.items():
                    (work / item).write_bytes(contents)
                info(f"  {'':<14} dtb and {len(modules)} kernel modules unpacked")
            elif name in (IMS_IMAGE, CAMERA_OVERLAY[0]):
                # Only a few files are kept, not the image
                unpacked = work / "unpacked"
                camera_files = [item for image, item in CAMERA_FILES if image == name]
                unpack_erofs(dest, unpacked, () if name == IMS_IMAGE else camera_files)
                dest.unlink()
                del digests[str(dest.relative_to(work))]
                if name == IMS_IMAGE and with_ims:
                    extract_ims(unpacked, work)
                    info(f"  {'':<14} {len(IMS_FILES)} IMS files unpacked")
                if with_camera:
                    for item in camera_files:
                        extract_camera(unpacked, work, name, item)
                        info(f"  {'':<14} {Path(item).name} unpacked")
                shutil.rmtree(unpacked)

        if not with_restore:
            (work / "stock/vendor_boot.img").unlink()
            (work / "stock").rmdir()
            del digests["stock/vendor_boot.img"]

        if with_camera:
            write_camera_modules(work)

        names = {"vendor": VENDOR, "device": DEVICE}
        (work / "BoardConfigVendor.mk").write_text(BOARD_CONFIG.format(**names))
        (work / f"{DEVICE}-vendor.mk").write_text(VENDOR_MK.format(**names))
        (work / "SHA256SUMS").write_text(
            "".join(f"{d}  {n}\n" for n, d in sorted(digests.items()))
        )

        work.chmod(0o755)
        if output.exists():
            shutil.rmtree(output)
        work.rename(output)
    except BaseException:
        shutil.rmtree(work, ignore_errors=True)
        raise
    return unknown


def default_output():
    # <top>/device/tecno/LK7/extract-blobs.py
    if SCRIPT_DIR.parts[-3:] == ("device", VENDOR, DEVICE):
        return SCRIPT_DIR.parents[2] / "vendor" / VENDOR / DEVICE
    return None


def check_output(output):
    """Refuse to replace a directory this script did not create."""
    if not output.exists():
        return
    if not output.is_dir():
        raise Error(f"{output} exists and is not a directory")
    marker = output / "BoardConfigVendor.mk"
    generated = marker.is_file() and "extract-blobs.py" in marker.read_text()
    if any(output.iterdir()) and not generated:
        raise Error(f"{output} has files this script did not create, not touching it")
    if (output / ".git").exists():
        raise Error(f"{output} is a git checkout, move it away or use --output")


def ask_source():
    if not sys.stdin.isatty():
        raise Error("choose a source: --adb or --images DIR")
    info("Where should the stock images come from?")
    info("  1) a connected phone, over adb (needs root, only reads)")
    info("  2) a firmware dump on this computer")
    while True:
        answer = input("Choice [1/2]: ").strip()
        if answer == "1":
            return True, None
        if answer == "2":
            path = input("Directory with the images: ").strip()
            if path:
                return False, path


def main():
    parser = argparse.ArgumentParser(
        description="Collect the stock images needed to build for the "
        "Tecno Pova 8 Pro (LK7). Asks for the source when none is given."
    )
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--adb", action="store_true", help="read from a connected phone")
    group.add_argument("--images", metavar="DIR", help="read from a firmware dump")
    parser.add_argument("-s", "--serial", help="adb serial, if several are connected")
    parser.add_argument(
        "--slot", choices=("a", "b"), help="slot to read (adb default: the active one)"
    )
    parser.add_argument(
        "-o", "--output", type=Path,
        help="output directory (default: vendor/tecno/LK7 of the source tree)",
    )
    parser.add_argument(
        "--no-restore", action="store_true",
        help="do not keep stock vendor_boot, init_boot and vbmeta images",
    )
    parser.add_argument(
        "--no-ims", action="store_true",
        help="skip the VoLTE/VoWiFi files, for builds with LK7_WITH_IMS=false",
    )
    parser.add_argument(
        "--camera", action="store_true",
        help="also take Tecno's camera app, reads 4 GB more",
    )
    args = parser.parse_args()

    output = args.output or default_output()
    if output is None:
        raise Error(
            "this script is not in device/tecno/LK7 of a source tree, "
            "pass --output DIR"
        )
    output = output.expanduser().absolute()
    check_output(output)
    if args.camera or not args.no_ims:
        check_erofs_tool()
    if args.camera:
        smali_tools()

    use_adb, images = args.adb, args.images
    if not use_adb and not images:
        use_adb, images = ask_source()

    if use_adb:
        source = AdbSource(args.serial, args.slot)
    else:
        source = ImagesSource(images, args.slot)

    info(f"Source: {source.description}")
    info(f"Output: {output}")
    unknown = extract(
        source, output, not args.no_restore, not args.no_ims, args.camera
    )
    if unknown:
        warn(
            "these images are not from the firmware this tree was written for: "
            + ", ".join(unknown)
            + "\nIf you did not mean to use another version, check the slot, and "
            "that the phone still has its stock boot images."
        )
    info("Done.")


if __name__ == "__main__":
    try:
        main()
    except Error as e:
        sys.exit(f"ERROR: {e}")
    except (KeyboardInterrupt, EOFError):
        sys.exit("\nAborted.")
