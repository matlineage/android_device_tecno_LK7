/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

/**
 * Turns sound into 15 bars from low to high notes. Like the foreground of the spectrum in the
 * status bar, they show the sound of this moment: no smoothing, no falling, a fixed scale.
 */
final class SpectrumBars {
    private static final int SIZE = Matrix.SIZE;
    private static final int FFT_SIZE = 2048;

    private static final float LOWEST_HZ = 50;
    private static final float HIGHEST_HZ = 15000;

    /**
     * From an empty to a full bar, in powers of 2 (6 dB). The status bar uses 19, but with so
     * few LEDs the bars would hardly move.
     */
    private static final float RANGE = 14;

    private final FFT mFft = new FFT(FFT_SIZE);
    private final float[] mSamples = new float[FFT_SIZE];
    private final float[] mWindow = new float[FFT_SIZE];
    private final float[] mMagnitudes = new float[FFT_SIZE / 2];
    /** The first FFT bin of each bar, and the end of the last one. */
    private final int[] mBins = new int[SIZE + 1];
    private final float[] mBars = new float[SIZE];

    SpectrumBars(int sampleRate) {
        // A Blackman-Harris window keeps a tone within a few bins over the whole RANGE. With a Hann
        // window, or one with its top near the newest sound, a low tone lights half of the bars.
        double sum = 0;
        for (int i = 0; i < FFT_SIZE; i++) {
            final double x = 2 * Math.PI * i / FFT_SIZE;
            mWindow[i] = (float) (0.35875 - 0.48829 * Math.cos(x) + 0.14128 * Math.cos(2 * x)
                    - 0.01168 * Math.cos(3 * x));
            sum += mWindow[i];
        }
        for (int i = 0; i < FFT_SIZE; i++) {
            // The loudest tone gets a magnitude of 1
            mWindow[i] *= (float) (2 / sum);
        }
        final double octaves = log2(HIGHEST_HZ / LOWEST_HZ);
        for (int i = 0; i <= SIZE; i++) {
            final double hz = LOWEST_HZ * Math.pow(2, octaves * i / SIZE);
            mBins[i] = (int) Math.round(hz * FFT_SIZE / sampleRate);
            if (i > 0) {
                mBins[i] = Math.max(mBins[i], mBins[i - 1] + 1);
            }
        }
    }

    /**
     * @param sound new samples from -1 to 1
     * @param count how many of them to use
     * @return a 15x15 picture for {@link Matrix#draw}
     */
    byte[] next(float[] sound, int count) {
        final int used = Math.min(count, FFT_SIZE);
        System.arraycopy(mSamples, used, mSamples, 0, FFT_SIZE - used);
        System.arraycopy(sound, count - used, mSamples, FFT_SIZE - used, used);
        mFft.calculate(mSamples, mWindow);
        mFft.getMagnitudes(mMagnitudes);

        for (int i = 0; i < SIZE; i++) {
            float magnitude = 0;
            for (int bin = mBins[i]; bin < mBins[i + 1]; bin++) {
                magnitude = Math.max(magnitude, mMagnitudes[bin]);
            }
            mBars[i] = (float) Math.max(0, 1 + log2(magnitude) / RANGE);
        }
        return paint();
    }

    private byte[] paint() {
        final byte[] pixels = new byte[SIZE * SIZE];
        for (int x = 0; x < SIZE; x++) {
            // The matrix is round and symmetric: columns miss as many LEDs as rows do
            final int inset = Matrix.ROW_INSETS[x];
            final int leds = SIZE - 2 * inset;
            for (int i = 0; i < leds; i++) {
                final float lit = Math.max(0, Math.min(1, mBars[x] * leds - i));
                // LEDs look brighter than their value
                pixels[(SIZE - 1 - inset - i) * SIZE + x] = (byte) Math.round(255 * lit * lit);
            }
        }
        return pixels;
    }

    private static double log2(double value) {
        return Math.log(value) / Math.log(2);
    }
}
