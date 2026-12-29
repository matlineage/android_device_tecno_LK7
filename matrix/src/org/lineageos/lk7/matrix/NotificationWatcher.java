/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

import android.app.Notification;
import android.app.NotificationManager;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.HashSet;
import java.util.Set;
import java.util.function.IntConsumer;

/** Reports the effect to play for each notification that alerts the user. */
class NotificationWatcher extends NotificationListenerService {
    private final IntConsumer mCallback;
    private final Set<String> mSeen = new HashSet<>();

    NotificationWatcher(IntConsumer callback) {
        mCallback = callback;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn, RankingMap rankingMap) {
        final boolean isNew = mSeen.add(sbn.getKey());
        final Notification notification = sbn.getNotification();
        if (!isNew && (notification.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0) {
            return;
        }
        if (sbn.isOngoing() || (notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            return;
        }

        final Ranking ranking = new Ranking();
        if (!rankingMap.getRanking(sbn.getKey(), ranking)
                || ranking.getImportance() < NotificationManager.IMPORTANCE_DEFAULT
                || ranking.isSuspended()
                || !ranking.matchesInterruptionFilter()) {
            return;
        }

        if (Notification.CATEGORY_MISSED_CALL.equals(notification.category)) {
            mCallback.accept(Matrix.EFFECT_MISSED_CALL);
        } else {
            mCallback.accept(effectFor(sbn.getPackageName()));
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        mSeen.remove(sbn.getKey());
    }

    /** The same choice as the stock configuration. */
    private static int effectFor(String packageName) {
        return switch (packageName) {
            case "com.whatsapp" -> 7;
            case "com.google.android.apps.messaging" -> 8;
            case "com.android.chrome" -> 9;
            case "com.facebook.katana", "com.facebook.lite" -> 10;
            case "com.facebook.orca" -> 11;
            case "com.instagram.android" -> 12;
            case "com.whatsapp.w4b" -> 13;
            case "com.truecaller" -> 14;
            case "org.telegram.messenger", "org.telegram.messenger.web" -> 15;
            case "com.google.android.gm" -> 16;
            case "com.snapchat.android" -> 17;
            default -> Matrix.EFFECT_NOTIFICATION;
        };
    }
}
