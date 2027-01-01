#!/usr/bin/env python3
#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#
"""Patches Tecno's camera app. The result has no signature, the build signs it."""

import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

PROXY = "com/transsion/camera/adapter/CameraProxy2Impl.smali"
ACTIVITY = "com/transsion/camera/app/BaseCameraActivity.smali"
SECURE_ACTIVITY = "com/transsion/camera/app/SecureCameraActivity.smali"
CP = "Lcom/transsion/camera/adapter/CameraProxy2Impl;"
API = "31"  # minSdkVersion of the app


class PatchError(Exception):
    pass


# The app passes every output of the session to finalizeOutputConfigurations().
# Android 17 refuses the ones that were complete from the start. After that error
# the app kept its list, so it never set up the camera for video. Pass only the
# outputs that got their surface now, and drop the list first.
FINALIZE_OLD = f"""\
    iget-object v0, p0, {CP}->mSession:Landroid/hardware/camera2/CameraCaptureSession;

    if-eqz v0, :cond_b8

    iget-object v1, p0, {CP}->mDeferredOutputConfigs:Ljava/util/List;

    invoke-virtual {{v0, v1}}, Landroid/hardware/camera2/CameraCaptureSession;->finalizeOutputConfigurations(Ljava/util/List;)V

    :cond_b8
    const/4 v0, 0x1

    iput-boolean v0, p0, {CP}->mIsFinalizeConfigured:Z

    const/4 v0, 0x0

    iput-object v0, p0, {CP}->mDeferredOutputConfigs:Ljava/util/List;

    invoke-direct {{p0}}, {CP}->clearDeferredConfigIndices()V
"""
FINALIZE_NEW = f"""\
    const/4 v0, 0x1

    iput-boolean v0, p0, {CP}->mIsFinalizeConfigured:Z

    invoke-static {{v3, v0}}, {CP}->lk7FilterConfigs(Ljava/util/List;Z)Ljava/util/List;

    move-result-object v3

    const/4 v0, 0x0

    iput-object v0, p0, {CP}->mDeferredOutputConfigs:Ljava/util/List;

    invoke-direct {{p0}}, {CP}->clearDeferredConfigIndices()V

    invoke-interface {{v3}}, Ljava/util/List;->isEmpty()Z

    move-result v0

    if-nez v0, :cond_c1

    iget-object v0, p0, {CP}->mSession:Landroid/hardware/camera2/CameraCaptureSession;

    invoke-virtual {{v0, v3}}, Landroid/hardware/camera2/CameraCaptureSession;->finalizeOutputConfigurations(Ljava/util/List;)V
"""
COLLECT_OLD = """\
    if-nez v1, :cond_c1

    const/4 v1, 0x0

    const-string/jumbo v2, "preview"
"""
COLLECT_NEW = f"""\
    if-nez v1, :cond_c1

    const/4 v1, 0x0

    iget-object v3, p0, {CP}->mDeferredOutputConfigs:Ljava/util/List;

    invoke-static {{v3, v1}}, {CP}->lk7FilterConfigs(Ljava/util/List;Z)Ljava/util/List;

    move-result-object v3

    const-string/jumbo v2, "preview"
"""
# Returns the outputs that have a surface (p1 = true) or have none (p1 = false)
FILTER_METHOD = """
.method private static lk7FilterConfigs(Ljava/util/List;Z)Ljava/util/List;
    .registers 6

    new-instance v0, Ljava/util/ArrayList;

    invoke-direct {v0}, Ljava/util/ArrayList;-><init>()V

    invoke-interface {p0}, Ljava/util/List;->iterator()Ljava/util/Iterator;

    move-result-object p0

    :goto_next
    invoke-interface {p0}, Ljava/util/Iterator;->hasNext()Z

    move-result v1

    if-eqz v1, :cond_done

    invoke-interface {p0}, Ljava/util/Iterator;->next()Ljava/lang/Object;

    move-result-object v1

    check-cast v1, Landroid/hardware/camera2/params/OutputConfiguration;

    invoke-virtual {v1}, Landroid/hardware/camera2/params/OutputConfiguration;->getSurface()Landroid/view/Surface;

    move-result-object v2

    if-eqz v2, :cond_open

    if-eqz p1, :goto_next

    goto :goto_add

    :cond_open
    if-nez p1, :goto_next

    :goto_add
    invoke-interface {v0, v1}, Ljava/util/List;->add(Ljava/lang/Object;)Z

    goto :goto_next

    :cond_done
    return-object v0
.end method
"""

# The gallery button. Only Google Photos knows the old, unofficial action.
REVIEW_OLD = '"com.android.camera.action.REVIEW"'
REVIEW_NEW = '"android.provider.action.REVIEW"'
# On the lock screen, the action that may show just this photo without unlocking
SECURE_OLD = """\
    const-string p2, "isCamera"

    invoke-virtual {p1, p2}, Landroid/content/Intent;->removeExtra(Ljava/lang/String;)V
"""
SECURE_NEW = (
    """\
    const-string/jumbo p2, "android.provider.action.REVIEW_SECURE"

    invoke-virtual {p1, p2}, Landroid/content/Intent;->setAction(Ljava/lang/String;)Landroid/content/Intent;

"""
    + SECURE_OLD
)


def split_method(text, name):
    """Returns the text before, in and after the only method with this name."""
    lines = text.splitlines(keepends=True)
    starts = [
        i
        for i, line in enumerate(lines)
        if line.startswith(".method ") and f" {name}(" in line
    ]
    if len(starts) != 1:
        raise PatchError(f"{name}: found {len(starts)} times")
    end = lines.index(".end method\n", starts[0]) + 1
    return "".join(lines[: starts[0]]), "".join(lines[starts[0] : end]), "".join(lines[end:])


def replace_once(text, old, new, what):
    if text.count(old) != 1:
        raise PatchError(f"{what}: the code is not the expected version")
    return text.replace(old, new)


def patch_method(path, name, changes, added=""):
    before, method, after = split_method(path.read_text(), name)
    for old, new in changes:
        method = replace_once(method, old, new, f"{path.name} {name}")
    path.write_text(before + method + added + after)


def patch_smali(root):
    patch_method(
        root / PROXY,
        "finalizeConfigSession",
        [
            ("    .registers 4\n", "    .registers 5\n"),
            (COLLECT_OLD, COLLECT_NEW),
            (FINALIZE_OLD, FINALIZE_NEW),
        ],
        FILTER_METHOD,
    )
    patch_method(root / ACTIVITY, "buildGotoGalleryIntent", [(REVIEW_OLD, REVIEW_NEW)])
    patch_method(root / SECURE_ACTIVITY, "buildGotoGalleryIntent", [(SECURE_OLD, SECURE_NEW)])


def patch_dex(dex, baksmali, smali):
    """Patches one dex file. The tools are commands, as lists."""
    with tempfile.TemporaryDirectory(prefix="lk7-camera-") as tmp:
        tmp = Path(tmp)
        (tmp / "in.dex").write_bytes(dex)
        # Without debug info, so that the code to replace has no line numbers in it
        subprocess.run(
            [*baksmali, "d", "-a", API, "--di", "false", "-o", tmp / "smali", tmp / "in.dex"],
            check=True,
        )
        patch_smali(tmp / "smali")
        # One job, because the result is different every time with more
        subprocess.run(
            [*smali, "a", "-a", API, "-j", "1", "-o", tmp / "out.dex", tmp / "smali"],
            check=True,
        )
        return (tmp / "out.dex").read_bytes()


def is_signature(name):
    return name == "META-INF/MANIFEST.MF" or (
        name.startswith("META-INF/")
        and name.count("/") == 1
        and name.endswith((".SF", ".RSA", ".DSA", ".EC"))
    )


def rewrite_apk(src, dst, replace):
    """Copies an APK without its signature, with some files replaced, and aligned."""
    with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w") as zout:
        for info in zin.infolist():
            if is_signature(info.filename):
                continue
            data = replace.get(info.filename)
            if data is None:
                data = zin.read(info)
            new = zipfile.ZipInfo(info.filename, (2009, 1, 1, 0, 0, 0))
            new.compress_type = info.compress_type
            new.external_attr = info.external_attr
            if info.compress_type == zipfile.ZIP_STORED:
                align = 16384 if info.filename.endswith(".so") else 4
                start = zout.fp.tell() + 30 + len(info.filename.encode())
                pad = -start % align
                if pad:
                    # 0xd935 is zipalign's extra field: alignment, then zeros
                    pad += align if pad < 6 else 0
                    pad += align if pad < 6 else 0
                    new.extra = struct.pack("<HHH", 0xD935, pad - 4, align) + bytes(pad - 6)
            zout.writestr(new, data)


def find_dex(apk):
    """Returns the name of the dex file that has the classes to patch."""
    with zipfile.ZipFile(apk) as z:
        for name in z.namelist():
            if name.startswith("classes") and name.endswith(".dex"):
                data = z.read(name)
                if b"mDeferredOutputConfigs\0" in data and CP.encode() + b"\0" in data:
                    return name, data
    raise PatchError("the class to patch was not found")


def patch_apk(src, dst, baksmali=("baksmali",), smali=("smali",)):
    name, dex = find_dex(src)
    rewrite_apk(src, dst, {name: patch_dex(dex, baksmali, smali)})


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(f"Usage: {sys.argv[0]} <TranssionCamera.apk> <output.apk>")
    patch_apk(Path(sys.argv[1]), Path(sys.argv[2]))
