/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrixdemo;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.ViewGroup.LayoutParams;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lineageos.lk7.matrix.IMatrixService;
import org.lineageos.lk7.matrix.IMatrixSession;

/** Plays animations on the LED matrix while it is open. Tap for the next one. */
public class DemoActivity extends Activity {
    private static final String MATRIX_PACKAGE = "org.lineageos.lk7.matrix";
    private static final String PERMISSION = MATRIX_PACKAGE + ".permission.DRAW";
    private static final long FRAME_MS = 33;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final IBinder mToken = new Binder();
    private final Runnable mNextFrame = this::drawFrame;

    private PreviewView mPreview;
    private TextView mTitle;
    private TextView mStatus;
    private Animation mAnimation = Animation.FIREWORKS;
    private IMatrixSession mSession;
    private boolean mBound;

    private final ServiceConnection mConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            try {
                mSession = IMatrixService.Stub.asInterface(binder).open(mToken);
                mStatus.setText(mSession != null
                        ? R.string.playing : R.string.busy);
            } catch (RemoteException e) {
                mSession = null;
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            mSession = null;
            mStatus.setText(R.string.lost);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        final LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(Color.BLACK);
        final int padding = (int) (24 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding * 2, padding, padding * 2);

        mTitle = addText(layout, 24);
        mPreview = new PreviewView(this);
        layout.addView(mPreview, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        mStatus = addText(layout, 16);
        addText(layout, 16).setText(R.string.next);

        layout.setOnClickListener(view -> {
            final Animation[] all = Animation.values();
            mAnimation = all[(mAnimation.ordinal() + 1) % all.length];
            mTitle.setText(mAnimation.title);
        });
        mTitle.setText(mAnimation.title);
        setContentView(layout);

        if (checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {PERMISSION}, 0);
        }
    }

    // Android calls this again after the permission dialog closes
    @Override
    protected void onResume() {
        super.onResume();
        if (!mBound) {
            connect();
        }
        mHandler.removeCallbacks(mNextFrame);
        mHandler.post(mNextFrame);
    }

    @Override
    protected void onStop() {
        mHandler.removeCallbacks(mNextFrame);
        if (mSession != null) {
            try {
                mSession.close();
            } catch (RemoteException e) {
                // Nothing to close
            }
            mSession = null;
        }
        if (mBound) {
            unbindService(mConnection);
            mBound = false;
        }
        super.onStop();
    }

    private void connect() {
        if (checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            mStatus.setText(R.string.no_permission);
            return;
        }
        final Intent intent = new Intent()
                .setClassName(MATRIX_PACKAGE, MATRIX_PACKAGE + ".LiveService");
        mBound = bindService(intent, mConnection, Context.BIND_AUTO_CREATE);
        if (!mBound) {
            unbindService(mConnection);
            mStatus.setText(R.string.no_matrix);
        }
    }

    private void drawFrame() {
        final byte[] pixels = mAnimation.frame(SystemClock.uptimeMillis() / 1000.0);
        mPreview.show(pixels);
        if (mSession != null) {
            try {
                mSession.draw(pixels);
            } catch (RemoteException e) {
                mSession = null;
            }
        }
        mHandler.postDelayed(mNextFrame, FRAME_MS);
    }

    private TextView addText(LinearLayout layout, int size) {
        final TextView text = new TextView(this);
        text.setTextSize(size);
        text.setTextColor(Color.WHITE);
        text.setGravity(Gravity.CENTER);
        layout.addView(text);
        return text;
    }
}
