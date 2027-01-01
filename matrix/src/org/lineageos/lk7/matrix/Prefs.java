/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import java.time.LocalTime;

/** The keys and defaults here match res/xml/matrix_settings.xml. */
final class Prefs {
    static final String ENABLE = "enable";
    static final String NOTIFICATIONS = "notifications";
    static final String CALLS = "calls";
    static final String CHARGING = "charging";
    static final String APPS = "apps";
    static final String MUSIC = "music";
    static final String NIGHT = "night";
    static final String TEST = "test";

    private static final String BRIGHTNESS = "brightness";

    // The stock configuration limits the matrix to these hours
    private static final int DAY_START_HOUR = 7;
    private static final int DAY_END_HOUR = 22;

    private Prefs() {}

    static boolean isEnabled(Context context) {
        return get(context).getBoolean(ENABLE, true);
    }

    /** Whether something may be shown now for one of the event keys above. */
    static boolean isAllowed(Context context, String event) {
        final SharedPreferences prefs = get(context);
        // Music is the only event that is off until the user turns it on
        if (!prefs.getBoolean(ENABLE, true)
                || !prefs.getBoolean(event, !MUSIC.equals(event))) {
            return false;
        }
        final int hour = LocalTime.now().getHour();
        final boolean isDay = hour >= DAY_START_HOUR && hour < DAY_END_HOUR;
        return isDay || !prefs.getBoolean(NIGHT, false);
    }

    static int brightness(Context context) {
        return get(context).getInt(BRIGHTNESS, 50);
    }

    private static SharedPreferences get(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }
}
