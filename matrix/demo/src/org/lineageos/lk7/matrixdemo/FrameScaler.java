/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrixdemo;

import java.nio.ByteBuffer;
import java.util.Arrays;

/** Turns camera pictures into frames for the matrix. */
class FrameScaler {
    private static final int SIZE = Animation.SIZE;
    /** Pixels to look at per LED, in each direction. */
    private static final int SAMPLES = 8;
    /** Keeps noise in a dark or even picture from being blown up. */
    private static final double MIN_CONTRAST = 40;

    private double mDark = -1;
    private double mBright;

    /**
     * @param luma the Y plane of the picture
     * @param rotation how far to turn the picture clockwise, in steps of 90 degrees
     * @param mirror swap left and right after turning it
     */
    byte[] scale(ByteBuffer luma, int rowStride, int pixelStride, int width, int height,
            int rotation, boolean mirror) {
        // The largest square in the middle
        final int side = Math.min(width, height);
        final int left = (width - side) / 2;
        final int top = (height - side) / 2;
        final int step = Math.max(1, side / (SIZE * SAMPLES));

        final long[] sum = new long[SIZE * SIZE];
        final int[] count = new int[SIZE * SIZE];
        for (int b = step / 2; b < side; b += step) {
            for (int a = step / 2; a < side; a += step) {
                int x;
                final int y;
                switch (rotation) {
                    case 90:
                        x = side - 1 - b;
                        y = a;
                        break;
                    case 180:
                        x = side - 1 - a;
                        y = side - 1 - b;
                        break;
                    case 270:
                        x = b;
                        y = side - 1 - a;
                        break;
                    default:
                        x = a;
                        y = b;
                }
                if (mirror) {
                    x = side - 1 - x;
                }
                final int led = y * SIZE / side * SIZE + x * SIZE / side;
                sum[led] += luma.get((top + b) * rowStride + (left + a) * pixelStride) & 0xff;
                count[led]++;
            }
        }

        final double[] light = new double[sum.length];
        for (int i = 0; i < light.length; i++) {
            light[i] = (double) sum[i] / Math.max(1, count[i]);
        }
        return stretch(light);
    }

    /** Uses the full range of the LEDs. They have few pixels, so contrast is all there is. */
    private byte[] stretch(double[] light) {
        final double[] sorted = new double[light.length];
        int leds = 0;
        for (int i = 0; i < light.length; i++) {
            if (Animation.hasLed(i)) {
                sorted[leds++] = light[i];
            }
        }
        Arrays.sort(sorted, 0, leds);
        final double dark = sorted[leds / 20];
        final double bright = sorted[leds - 1 - leds / 20];
        // Follow slowly, or the picture flickers when something moves
        final double speed = mDark < 0 ? 1 : 0.15;
        mDark = Math.max(0, mDark) + speed * (dark - Math.max(0, mDark));
        mBright += speed * (bright - mBright);

        final double range = Math.max(MIN_CONTRAST, mBright - mDark);
        final byte[] pixels = new byte[light.length];
        for (int i = 0; i < pixels.length; i++) {
            final double value = Math.max(0, Math.min(1, (light[i] - mDark) / range));
            // Camera pictures have gamma, LEDs do not
            pixels[i] = (byte) Math.round(255 * Math.pow(value, 2));
        }
        return pixels;
    }
}
