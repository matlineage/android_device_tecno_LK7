/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

interface IMatrixSession {
    /**
     * Shows one frame.
     *
     * @param pixels 225 brightness values (0 to 255 as unsigned bytes) for the 15x15
     *               grid, row by row from the top left. Positions without an LED are
     *               ignored.
     */
    oneway void draw(in byte[] pixels);

    /** Turns the lights off and lets other apps use the matrix. */
    void close();
}
