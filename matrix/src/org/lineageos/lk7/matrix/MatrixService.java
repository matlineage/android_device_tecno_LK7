/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.telephony.TelephonyManager;
import android.util.Log;

/** Turns notifications, incoming calls and charging into animations. */
public class MatrixService extends Service {
    private static final String TAG = "LK7Matrix";

    // The stock notification animations take up to 4 seconds
    private static final long MIN_NOTIFICATION_INTERVAL_MS = 4000;

    private final NotificationWatcher mNotifications =
            new NotificationWatcher(this::onNotificationEffect);
    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) {
                onCallState(intent.getStringExtra(TelephonyManager.EXTRA_STATE));
            } else if (Intent.ACTION_POWER_CONNECTED.equals(intent.getAction())) {
                onPowerConnected();
            }
        }
    };

    private Matrix mMatrix;
    private boolean mRinging;
    private boolean mWatching;
    private long mLastNotification = -MIN_NOTIFICATION_INTERVAL_MS;

    /** Starts or stops the service to match the main switch. */
    static void update(Context context) {
        final Intent intent = new Intent(context, MatrixService.class);
        if (Prefs.isEnabled(context)) {
            context.startService(intent);
        } else {
            context.stopService(intent);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mMatrix = new Matrix();

        final IntentFilter filter = new IntentFilter();
        filter.addAction(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        registerReceiver(mReceiver, filter, Context.RECEIVER_NOT_EXPORTED);

        try {
            mNotifications.registerAsSystemService(this,
                    new ComponentName(this, NotificationWatcher.class), UserHandle.USER_ALL);
            mWatching = true;
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "Cannot listen for notifications", e);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (mWatching) {
            try {
                mNotifications.unregisterAsSystemService();
            } catch (RemoteException | RuntimeException e) {
                Log.e(TAG, "Cannot stop listening for notifications", e);
            }
        }
        unregisterReceiver(mReceiver);
        mMatrix.stop();
        mMatrix.close();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void onNotificationEffect(int effect) {
        final long now = SystemClock.elapsedRealtime();
        if (mRinging || now - mLastNotification < MIN_NOTIFICATION_INTERVAL_MS
                || !Prefs.isAllowed(this, Prefs.NOTIFICATIONS)) {
            return;
        }
        mLastNotification = now;
        mMatrix.play(effect, Prefs.brightness(this));
    }

    private void onCallState(String state) {
        final boolean ringing = TelephonyManager.EXTRA_STATE_RINGING.equals(state);
        if (ringing == mRinging) {
            return;
        }
        if (!ringing) {
            mRinging = false;
            mMatrix.stop();
        } else if (Prefs.isAllowed(this, Prefs.CALLS) && !isDoNotDisturbOn()) {
            mRinging = true;
            mMatrix.playForever(Matrix.EFFECT_CALL, Prefs.brightness(this));
        }
    }

    private void onPowerConnected() {
        if (mRinging || !Prefs.isAllowed(this, Prefs.CHARGING)) {
            return;
        }
        final int level = getSystemService(BatteryManager.class)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        if (level >= 0 && level <= 100) {
            mMatrix.playBattery(Matrix.EFFECT_CHARGING, Prefs.brightness(this), level);
        }
    }

    private boolean isDoNotDisturbOn() {
        return getSystemService(NotificationManager.class).getCurrentInterruptionFilter()
                > NotificationManager.INTERRUPTION_FILTER_ALL;
    }
}
