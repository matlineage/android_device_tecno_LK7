/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.hardware.tranled;

/** The order of the fields is the wire format, do not change it. */
parcelable TranLedColor {
    int StartColor;
    int num;
    int EndColor;
}
