/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrixdemo;

/** The numbers of the countdown, as frames for the matrix. */
final class Digits {
    private static final int LEFT = 4;
    private static final int TOP = 3;
    private static final String[][] SHAPES = {
        {
            "  ##   ",
            " ###   ",
            "####   ",
            "  ##   ",
            "  ##   ",
            "  ##   ",
            "  ##   ",
            "  ##   ",
            "###### ",
        }, {
            " ##### ",
            "##   ##",
            "     ##",
            "     ##",
            "   ### ",
            " ###   ",
            "##     ",
            "##     ",
            "#######",
        }, {
            " ##### ",
            "##   ##",
            "     ##",
            "     ##",
            "  #### ",
            "     ##",
            "     ##",
            "##   ##",
            " ##### ",
        },
    };

    private Digits() {
    }

    /** @param digit 1, 2 or 3 */
    static byte[] frame(int digit) {
        final byte[] pixels = new byte[Animation.SIZE * Animation.SIZE];
        final String[] shape = SHAPES[digit - 1];
        for (int y = 0; y < shape.length; y++) {
            for (int x = 0; x < shape[y].length(); x++) {
                if (shape[y].charAt(x) == '#') {
                    pixels[(TOP + y) * Animation.SIZE + LEFT + x] = (byte) 255;
                }
            }
        }
        return pixels;
    }
}
