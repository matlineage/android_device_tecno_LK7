/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.hardware.tranled;

import vendor.hardware.tranled.TranLedEvent;
import vendor.hardware.tranled.TranLedRingBufferFds;
import vendor.hardware.tranled.TranLedRingBufferInfo;

/**
 * The parts of the stock LED matrix HAL that are used here. The explicit numbers
 * are the positions of the methods in the full interface. See docs/LED_MATRIX.md.
 */
interface ITranLed {
    boolean TranSetEffect(in TranLedEvent event) = 2;
    boolean TranLedCtrl(in int[] data) = 8;
    TranLedRingBufferFds getRingBuffer() = 9;
    TranLedRingBufferInfo getRingBufferInfo() = 10;
    void notifyDataAvailable(in int[] data) = 11;
}
