/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.taptowake;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;

import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Passes the "Tap to wake" setting to the touch driver, the stock power HAL does not.
 * The driver only looks at it when the screen turns off, so this has to run from boot on.
 */
public class TapToWakeApp extends Application {
    private static final String TAG = "LK7TapToWake";

    private static final String NODE = "/proc/gesture_function";
    private static final String DOUBLE_TAP_ON = "cc1";
    private static final String DOUBLE_TAP_OFF = "cc2";

    @Override
    public void onCreate() {
        super.onCreate();

        // One process handles all users
        if (!getUser().isSystem()) {
            return;
        }

        getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.DOUBLE_TAP_TO_WAKE), false,
                new ContentObserver(new Handler(Looper.getMainLooper())) {
                    @Override
                    public void onChange(boolean selfChange) {
                        update();
                    }
                }, UserHandle.USER_ALL);

        registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                update();
            }
        }, new IntentFilter(Intent.ACTION_USER_SWITCHED), Context.RECEIVER_NOT_EXPORTED);

        update();
    }

    private void update() {
        boolean enabled = Settings.Secure.getIntForUser(getContentResolver(),
                Settings.Secure.DOUBLE_TAP_TO_WAKE, 0, UserHandle.USER_CURRENT) != 0;
        try (FileOutputStream out = new FileOutputStream(NODE)) {
            out.write((enabled ? DOUBLE_TAP_ON : DOUBLE_TAP_OFF)
                    .getBytes(StandardCharsets.US_ASCII));
            Log.i(TAG, "Double tap " + (enabled ? "on" : "off"));
        } catch (IOException e) {
            Log.e(TAG, "Could not write " + NODE, e);
        }
    }
}
