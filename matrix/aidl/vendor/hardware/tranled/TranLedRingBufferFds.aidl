/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.hardware.tranled;

import android.os.ParcelFileDescriptor;

/** The order of the fields is the wire format, do not change it. */
parcelable TranLedRingBufferFds {
    ParcelFileDescriptor headFd;
    List<ParcelFileDescriptor> dataFds;
}
