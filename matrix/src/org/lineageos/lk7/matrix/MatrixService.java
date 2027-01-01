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

/** Turns notifications, incoming calls, charging and music into animations. */
public class MatrixService extends Service {
    private static final String TAG = "LK7Matrix";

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

    private final Matrix mMatrix = Matrix.get();
    private Spectrum mSpectrum;
    private boolean mRinging;
    private boolean mWatching;
    private long mLastNotification = -Matrix.EFFECT_DURATION_MS;

    /** Starts or stops the service to match the main switch, and applies other settings. */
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

        final IntentFilter filter = new IntentFilter();
        filter.addAction(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        registerReceiver(mReceiver, filter, Context.RECEIVER_NOT_EXPORTED);

        mSpectrum = new Spectrum(this);
        mSpectrum.start();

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
        mSpectrum.update();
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
        mSpectrum.stop();
        mMatrix.stop();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void onNotificationEffect(int effect) {
        final long now = SystemClock.elapsedRealtime();
        if (mRinging || now - mLastNotification < Matrix.EFFECT_DURATION_MS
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
