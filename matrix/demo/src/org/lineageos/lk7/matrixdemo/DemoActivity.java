/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrixdemo;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.ViewGroup.LayoutParams;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Plays animations on the LED matrix while it is open. Tap for the next one. */
public class DemoActivity extends Activity {
    private static final long FRAME_MS = 33;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mNextFrame = this::drawFrame;

    private MatrixConnection mMatrix;
    private PreviewView mPreview;
    private TextView mTitle;
    private TextView mStatus;
    private Animation mAnimation = Animation.FIREWORKS;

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
        mMatrix = new MatrixConnection(this, mStatus::setText);

        if (checkSelfPermission(MatrixConnection.PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {MatrixConnection.PERMISSION}, 0);
        }
    }

    // Android calls this again after the permission dialog closes
    @Override
    protected void onResume() {
        super.onResume();
        mMatrix.open();
        mHandler.removeCallbacks(mNextFrame);
        mHandler.post(mNextFrame);
    }

    @Override
    protected void onStop() {
        mHandler.removeCallbacks(mNextFrame);
        mMatrix.close();
        super.onStop();
    }

    private void drawFrame() {
        final byte[] pixels = mAnimation.frame(SystemClock.uptimeMillis() / 1000.0);
        mPreview.show(pixels);
        mMatrix.draw(pixels);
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
