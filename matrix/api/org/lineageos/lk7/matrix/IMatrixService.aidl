/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

import org.lineageos.lk7.matrix.IMatrixSession;

/** Lets apps draw on the LED matrix. See docs/LED_MATRIX.md for an example. */
interface IMatrixService {
    /**
     * Reserves the matrix for the caller. Only one app can have it at a time.
     *
     * @param client any Binder object of the caller; when its process dies, the
     *               session is closed
     * @return null if another app has the matrix
     */
    @nullable IMatrixSession open(IBinder client);
}
