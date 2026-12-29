/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.hardware.tranled;

import vendor.hardware.tranled.TranLedColor;

/** The order of the fields is the wire format, do not change it. */
parcelable TranLedEvent {
    int Handler;
    int Effect_id;
    List<TranLedColor> LedColor;
    int Brightness;
    int Loop;
    int Frequency;
    int Scale;
    int Time;
    int Temp;
    int Weather;
    int BatteryLevel;
    int Timer;
    int para;
    int para2;
    int para3;
    int para4;
}
