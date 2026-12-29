/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.Log;

import vendor.hardware.tranled.ITranLed;
import vendor.hardware.tranled.TranLedColor;
import vendor.hardware.tranled.TranLedEvent;

import java.util.List;

/** Plays the animations stored in /odm/etc/led through the stock HAL. */
final class Matrix {
    private static final String TAG = "LK7Matrix";
    private static final String SERVICE = "vendor.hardware.tranled.ITranLed/default";

    // Effect ids from /odm/etc/led/tran_led.xml
    static final int EFFECT_NOTIFICATION = 18;
    static final int EFFECT_MISSED_CALL = 19;
    static final int EFFECT_CALL = 42;
    static final int EFFECT_CHARGING = 48;
    private static final int EFFECT_OFF = 0;

    // TranLedEvent.Handler tells the HAL which fields are set
    private static final int HAS_ID = 1;
    private static final int HAS_BRIGHTNESS = 1 << 2;
    private static final int HAS_LOOP = 1 << 3;
    private static final int HAS_BATTERY = 1 << 9;

    private static final int LOOP_ONCE = 1;
    private static final int LOOP_FOREVER = 255;

    private final HandlerThread mThread = new HandlerThread(TAG);
    private final Handler mHandler;

    Matrix() {
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
    }

    void play(int effect, int brightness) {
        send(event(effect, brightness, LOOP_ONCE));
    }

    void playForever(int effect, int brightness) {
        send(event(effect, brightness, LOOP_FOREVER));
    }

    void playBattery(int effect, int brightness, int level) {
        final TranLedEvent event = event(effect, brightness, LOOP_ONCE);
        event.Handler |= HAS_BATTERY;
        event.BatteryLevel = level;
        send(event);
    }

    void stop() {
        final TranLedEvent event = new TranLedEvent();
        event.Handler = HAS_ID;
        event.Effect_id = EFFECT_OFF;
        event.LedColor = List.of(new TranLedColor());
        send(event);
    }

    /** Sends what is still queued and ends the thread. */
    void close() {
        mThread.quitSafely();
    }

    private static TranLedEvent event(int effect, int brightness, int loop) {
        final TranLedEvent event = new TranLedEvent();
        event.Handler = HAS_ID | HAS_BRIGHTNESS | HAS_LOOP;
        event.Effect_id = effect;
        // The stock framework also sends one empty entry when there is no color
        event.LedColor = List.of(new TranLedColor());
        event.Brightness = brightness;
        event.Loop = loop;
        return event;
    }

    private void send(TranLedEvent event) {
        mHandler.post(() -> {
            final ITranLed hal = ITranLed.Stub.asInterface(ServiceManager.checkService(SERVICE));
            if (hal == null) {
                Log.e(TAG, "LED HAL is not running");
                return;
            }
            try {
                if (!hal.TranSetEffect(event)) {
                    Log.w(TAG, "HAL refused effect " + event.Effect_id);
                }
            } catch (RemoteException | RuntimeException e) {
                Log.e(TAG, "Failed to set effect " + event.Effect_id, e);
            }
        });
    }
}
