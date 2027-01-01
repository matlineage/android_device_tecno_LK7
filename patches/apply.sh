#!/bin/bash
#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#
# Applies the source patches of one feature. Usage: apply.sh fingerprint|ims|camera|aperture
# Patches that are already applied are skipped. "repo sync" may drop them, run
# this again after syncing.

set -eu

PATCHES="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TOP="${TOP:-$(cd "$PATCHES/../../../.." && pwd)}"

case "$*" in
    fingerprint|ims|camera|aperture) ;;
    *)
        echo "Usage: $0 fingerprint|ims|camera|aperture" >&2
        exit 1
        ;;
esac
if [ ! -f "$TOP/build/envsetup.sh" ]; then
    echo "ERROR: $TOP is not an Android source tree" >&2
    exit 1
fi

for dir in "$PATCHES/$1"/*/; do
    project="$(basename "$dir" | tr _ /)"
    for patch in "$dir"*.patch; do
        name="$project: $(basename "$patch")"
        if git -C "$TOP/$project" apply --reverse --check "$patch" 2>/dev/null; then
            echo "$name is already applied"
        elif git -C "$TOP/$project" apply "$patch"; then
            echo "$name applied"
        else
            echo "ERROR: $name does not apply, the source has changed" >&2
            exit 1
        fi
    done
done
