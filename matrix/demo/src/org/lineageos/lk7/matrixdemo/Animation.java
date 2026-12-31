/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrixdemo;

import java.util.Random;

/** Animations for a 15x15 matrix. Each one only depends on the time. */
enum Animation {
    FIREWORKS("Fireworks") {
        private static final double INTERVAL = 1.8;
        private static final double RISE = 0.6;
        private static final int SPARKS = 14;

        @Override
        void render(double time, double[] out) {
            // Two rockets, half an interval apart
            launch(time, 1, out);
            launch(time + INTERVAL / 2, 2, out);
        }

        private void launch(double time, int rocket, double[] out) {
            final long number = (long) (time / INTERVAL);
            final double age = time - number * INTERVAL;
            final Random random = new Random(number * 7919 + rocket);
            final double x = 4 + random.nextDouble() * 6;
            final double top = 3 + random.nextDouble() * 4;
            if (age < RISE) {
                final double progress = age / RISE;
                final double y = SIZE - (SIZE - top) * (1 - (1 - progress) * (1 - progress));
                dot(out, x, y, 1);
                dot(out, x, y + 1.2, 0.35);
                return;
            }
            final double burst = (age - RISE) / (INTERVAL - RISE);
            final double radius = 6 * (1 - Math.pow(1 - burst, 3));
            for (int i = 0; i < SPARKS; i++) {
                final double angle = 2 * Math.PI * i / SPARKS + random.nextDouble() * 0.3;
                final double reach = radius * (0.7 + 0.3 * random.nextDouble());
                dot(out, x + reach * Math.cos(angle),
                        top + reach * Math.sin(angle) + 3 * burst * burst,
                        (1 - burst) * (1 - burst));
            }
        }
    },

    SPIRAL("Spiral") {
        @Override
        void render(double time, double[] out) {
            for (int i = 0; i < out.length; i++) {
                final double dx = i % SIZE - CENTER;
                final double dy = i / SIZE - CENTER;
                final double wave = Math.sin(2 * Math.atan2(dy, dx)
                        + 0.8 * Math.hypot(dx, dy) - 5 * time);
                out[i] = Math.pow((wave + 1) / 2, 3);
            }
        }
    },

    BOUNCE("Bouncing balls") {
        @Override
        void render(double time, double[] out) {
            // Draw a few older positions too, for a tail
            for (int age = 6; age >= 0; age--) {
                final double t = time - age * 0.035;
                final double light = Math.pow(0.6, age);
                dot(out, 2 + 10 * triangle(t * 0.37),
                        13 - 10 * Math.abs(Math.sin(t * 3.1)), light);
                dot(out, 2 + 10 * triangle(t * 0.29 + 0.6),
                        13 - 8 * Math.abs(Math.sin(t * 3.7 + 1)), light);
            }
        }
    },

    HEART("Heartbeat") {
        @Override
        void render(double time, double[] out) {
            // Two quick beats, then a pause
            final double phase = time % 1.2;
            final double beat = Math.exp(-60 * Math.pow(phase - 0.15, 2))
                    + 0.7 * Math.exp(-60 * Math.pow(phase - 0.45, 2));
            final double scale = 4.3 + 1.1 * beat;
            for (int i = 0; i < out.length; i++) {
                final double x = (i % SIZE - CENTER) / scale;
                final double y = (CENTER - 0.3 - i / SIZE) / scale;
                final double base = x * x + y * y - 1;
                final double edge = base * base * base - x * x * y * y * y;
                if (edge < 0) {
                    out[i] = 0.3 + 0.7 * Math.min(1, beat);
                }
            }
        }
    },

    PLASMA("Plasma") {
        @Override
        void render(double time, double[] out) {
            for (int i = 0; i < out.length; i++) {
                final double x = i % SIZE;
                final double y = i / SIZE;
                final double wave = Math.sin(x * 0.55 + time * 2)
                        + Math.sin(y * 0.45 - time * 1.6)
                        + Math.sin(Math.hypot(x - CENTER + 4 * Math.sin(time),
                                y - CENTER + 4 * Math.cos(time * 0.8)) * 0.9 - time * 3);
                out[i] = Math.pow((wave + 3) / 6, 2.5);
            }
        }
    };

    static final int SIZE = 15;
    static final int CENTER = SIZE / 2;

    final String title;

    Animation(String title) {
        this.title = title;
    }

    /** The matrix is round, there is no LED in the corners. */
    static boolean hasLed(int position) {
        return Math.hypot(position % SIZE - CENTER, position / SIZE - CENTER) < 7.4;
    }

    /** Fills in brightness values, where 0 is off and 1 or more is fully on. */
    abstract void render(double time, double[] out);

    byte[] frame(double time) {
        final double[] light = new double[SIZE * SIZE];
        render(time, light);
        final byte[] pixels = new byte[light.length];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (byte) Math.round(255 * Math.max(0, Math.min(1, light[i])));
        }
        return pixels;
    }

    /** Adds a soft dot, so that slow movement between two LEDs looks smooth. */
    static void dot(double[] out, double x, double y, double light) {
        for (int row = (int) y - 1; row <= (int) y + 2; row++) {
            for (int column = (int) x - 1; column <= (int) x + 2; column++) {
                if (row >= 0 && row < SIZE && column >= 0 && column < SIZE) {
                    final double near = 1 - Math.hypot(column - x, row - y) / 1.4;
                    out[row * SIZE + column] += light * Math.max(0, near);
                }
            }
        }
    }

    /** Goes from 0 to 1 and back once for every 1 in value. */
    static double triangle(double value) {
        final double phase = value - Math.floor(value);
        return phase < 0.5 ? 2 * phase : 2 - 2 * phase;
    }
}
