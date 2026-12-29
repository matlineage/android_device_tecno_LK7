/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        // One service handles all users
        if (Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(intent.getAction())
                && context.getUser().isSystem()) {
            MatrixService.update(context);
        }
    }
}
