/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.transsion.tranradionet.exts.knight;

import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;

/** The service behind this does not exist in Lineage. The IMS app handles a null result. */
public interface ITranKnightTelephony extends IInterface {
    String callExtractCallInfoPurpose(String info) throws RemoteException;

    abstract class Stub {
        public static ITranKnightTelephony asInterface(IBinder binder) {
            return null;
        }
    }
}
