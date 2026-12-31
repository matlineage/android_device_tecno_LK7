/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrixdemo;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;

import org.lineageos.lk7.matrix.IMatrixService;
import org.lineageos.lk7.matrix.IMatrixSession;

import java.util.function.IntConsumer;

/** Connects to the LK7Matrix app. Without a matrix, frames are ignored. */
class MatrixConnection implements ServiceConnection {
    private static final String MATRIX_PACKAGE = "org.lineageos.lk7.matrix";
    static final String PERMISSION = MATRIX_PACKAGE + ".permission.DRAW";

    private final IBinder mToken = new Binder();
    private final Context mContext;
    private final IntConsumer mStatus;

    private volatile IMatrixSession mSession;
    private boolean mBound;

    /** @param status gets a string resource when something changes */
    MatrixConnection(Context context, IntConsumer status) {
        mContext = context;
        mStatus = status;
    }

    void open() {
        if (mBound) {
            return;
        }
        if (mContext.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            mStatus.accept(R.string.no_permission);
            return;
        }
        final Intent intent = new Intent()
                .setClassName(MATRIX_PACKAGE, MATRIX_PACKAGE + ".LiveService");
        mBound = mContext.bindService(intent, this, Context.BIND_AUTO_CREATE);
        if (!mBound) {
            mContext.unbindService(this);
            mStatus.accept(R.string.no_matrix);
        }
    }

    /** Can be called from any thread. */
    void draw(byte[] pixels) {
        final IMatrixSession session = mSession;
        if (session != null) {
            try {
                session.draw(pixels);
            } catch (RemoteException e) {
                mSession = null;
            }
        }
    }

    void close() {
        final IMatrixSession session = mSession;
        mSession = null;
        if (session != null) {
            try {
                session.close();
            } catch (RemoteException e) {
                // Nothing to close
            }
        }
        if (mBound) {
            mContext.unbindService(this);
            mBound = false;
        }
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder binder) {
        try {
            mSession = IMatrixService.Stub.asInterface(binder).open(mToken);
            mStatus.accept(mSession != null ? R.string.playing : R.string.busy);
        } catch (RemoteException e) {
            mSession = null;
        }
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        mSession = null;
        mStatus.accept(R.string.lost);
    }
}
