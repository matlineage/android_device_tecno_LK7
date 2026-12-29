/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrixdemo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/** Shows the frame on the screen as well. */
class PreviewView extends View {
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private byte[] mPixels = new byte[Animation.SIZE * Animation.SIZE];

    PreviewView(Context context) {
        super(context);
    }

    void show(byte[] pixels) {
        mPixels = pixels;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float cell = Math.min(getWidth(), getHeight()) / (float) Animation.SIZE;
        final float left = (getWidth() - cell * Animation.SIZE) / 2;
        final float top = (getHeight() - cell * Animation.SIZE) / 2;
        for (int i = 0; i < mPixels.length; i++) {
            final int x = i % Animation.SIZE;
            final int y = i / Animation.SIZE;
            // The matrix is round, there is no LED in the corners
            if (Math.hypot(x - Animation.CENTER, y - Animation.CENTER) > 7.4) {
                continue;
            }
            final int light = 30 + (mPixels[i] & 0xff) * 225 / 255;
            mPaint.setColor(Color.rgb(light, light, light));
            canvas.drawCircle(left + (x + 0.5f) * cell, top + (y + 0.5f) * cell,
                    cell * 0.38f, mPaint);
        }
    }
}
