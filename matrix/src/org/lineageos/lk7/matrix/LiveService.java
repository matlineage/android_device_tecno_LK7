/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;

/** Lets apps with the DRAW permission show their own frames. */
public class LiveService extends Service {
    private static final String TAG = "LK7Matrix";

    private final Object mLock = new Object();
    private Session mSession;

    private final IMatrixService.Stub mBinder = new IMatrixService.Stub() {
        @Override
        public IMatrixSession open(IBinder client) {
            synchronized (mLock) {
                if (mSession != null || client == null) {
                    return null;
                }
                final Session session = new Session(client);
                try {
                    client.linkToDeath(session, 0);
                } catch (RemoteException e) {
                    return null; // Already dead
                }
                Log.i(TAG, "Matrix opened by uid " + Binder.getCallingUid());
                mSession = session;
                return session;
            }
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return mBinder;
    }

    @Override
    public void onDestroy() {
        final Session session;
        synchronized (mLock) {
            session = mSession;
        }
        if (session != null) {
            session.close();
        }
        super.onDestroy();
    }

    private final class Session extends IMatrixSession.Stub implements IBinder.DeathRecipient {
        private final IBinder mClient;

        Session(IBinder client) {
            mClient = client;
        }

        @Override
        public void draw(byte[] pixels) {
            if (pixels == null || pixels.length != Matrix.SIZE * Matrix.SIZE) {
                Log.w(TAG, "Ignoring a frame that does not have 225 pixels");
                return;
            }
            synchronized (mLock) {
                if (mSession != this) {
                    return;
                }
                if (Prefs.isAllowed(LiveService.this, Prefs.APPS)) {
                    Matrix.get().draw(pixels, Prefs.brightness(LiveService.this));
                } else {
                    Matrix.get().stopDrawing();
                }
            }
        }

        @Override
        public void close() {
            synchronized (mLock) {
                if (mSession != this) {
                    return;
                }
                mSession = null;
                Matrix.get().stopDrawing();
            }
            mClient.unlinkToDeath(this, 0);
        }

        @Override
        public void binderDied() {
            close();
        }
    }
}
