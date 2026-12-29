/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.hardware.tranled;

import vendor.hardware.tranled.TranLedEvent;

/**
 * The part of the stock LED matrix HAL that is used here. The explicit number is
 * the position of the method in the full interface; the HAL has 11 more.
 */
interface ITranLed {
    boolean TranSetEffect(in TranLedEvent event) = 2;
}
